package httpserver.server;

import httpserver.routing.Router;

import java.io.Closeable;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class HttpServer {
    private static final int DEFAULT_WORKERS = 8;
    private static final int DEFAULT_QUEUE_CAPACITY = 32;
    private static final System.Logger LOGGER = System.getLogger(HttpServer.class.getName());

    public enum State {
        STOPPED, RUNNING, STOPPING
    }

    private final int port;
    private final RequestHandler handler;
    private final int workerCount;
    private final int queueCapacity;
    private final Object lifecycle = new Object();
    private final CopyOnWriteArrayList<Consumer<State>> listeners = new CopyOnWriteArrayList<>();
    private final Queue<State> pendingStates = new ArrayDeque<>();

    private volatile State state = State.STOPPED;
    private ServerRun currentRun;
    private boolean publishingStates;

    public HttpServer(int port, Router router) {
        this(port, new RateLimitingHandler(new RoutingHandler(router), new RateLimiter(20, Duration.ofMinutes(1))));
    }

    public HttpServer(int port, RequestHandler handler) {
        this(port, handler, DEFAULT_WORKERS, DEFAULT_QUEUE_CAPACITY);
    }

    public HttpServer(int port, RequestHandler handler, int workerCount, int queueCapacity) {
        if (port < 0 || port > 65_535 || workerCount <= 0 || queueCapacity <= 0) {
            throw new IllegalArgumentException("Expected a valid port and positive worker and queue sizes");
        }
        this.port = port;
        this.handler = Objects.requireNonNull(handler);
        this.workerCount = workerCount;
        this.queueCapacity = queueCapacity;
    }

    public void start() throws IOException {
        synchronized (lifecycle) {
            if (state == State.RUNNING) {
                return;
            }
            if (state == State.STOPPING) {
                throw new IllegalStateException("Wait for the server to stop before restarting");
            }

            ServerSocket listener = new ServerSocket(port);
            var workers = new ThreadPoolExecutor(workerCount, workerCount, 0, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(queueCapacity));
            var run = new ServerRun(listener, workers);
            try {
                var acceptor = new Thread(() -> acceptConnections(run), "http-server-accept-" + listener.getLocalPort());
                acceptor.setDaemon(false);
                acceptor.start();
            } catch (RuntimeException | Error e) {
                closeQuietly(listener);
                workers.shutdownNow();
                throw e;
            }
            currentRun = run;
            recordState(State.RUNNING);
        }
        publishStates();
    }

    public CompletionStage<Void> stop() {
        CompletionStage<Void> stopped;
        synchronized (lifecycle) {
            if (currentRun == null) {
                return CompletableFuture.completedStage(null);
            }
            stopped = currentRun.stopped.minimalCompletionStage();
            beginShutdown(currentRun);
        }
        publishStates();
        return stopped;
    }

    public State state() {
        return state;
    }

    public boolean isRunning() {
        return state == State.RUNNING;
    }

    public int localPort() {
        synchronized (lifecycle) {
            if (state != State.RUNNING) {
                throw new IllegalStateException("The server is not running");
            }
            return currentRun.listener.getLocalPort();
        }
    }

    public void addLifecycleListener(Consumer<State> listener) {
        listeners.addIfAbsent(Objects.requireNonNull(listener));
    }

    public void removeLifecycleListener(Consumer<State> listener) {
        listeners.remove(listener);
    }

    private void acceptConnections(ServerRun run) {
        try {
            while (!run.listener.isClosed()) {
                submit(run, run.listener.accept());
            }
        } catch (IOException e) {
            if (!run.listener.isClosed()) {
                LOGGER.log(System.Logger.Level.WARNING, "Connection accept failed", e);
            }
        } finally {
            synchronized (lifecycle) {
                beginShutdown(run);
            }
            awaitWorkers(run.workers);
            synchronized (lifecycle) {
                currentRun = null;
                recordState(State.STOPPED);
            }
            run.stopped.complete(null);
            publishStates();
        }
    }

    private void submit(ServerRun run, Socket socket) {
        synchronized (lifecycle) {
            if (state != State.RUNNING) {
                closeQuietly(socket);
                return;
            }
            run.connections.add(socket);
            try {
                run.workers.execute(() -> handleConnection(run, socket));
            } catch (RejectedExecutionException e) {
                run.connections.remove(socket);
                closeQuietly(socket);
            }
        }
    }

    private void handleConnection(ServerRun run, Socket socket) {
        try {
            new ClientHandler(socket, handler, socket.getInetAddress().getHostAddress()).run();
        } finally {
            synchronized (lifecycle) {
                run.connections.remove(socket);
            }
        }
    }

    private void beginShutdown(ServerRun run) {
        if (state == State.STOPPING) {
            return;
        }
        recordState(State.STOPPING);
        closeQuietly(run.listener);
        run.connections.forEach(HttpServer::closeQuietly);
        run.connections.clear();
        run.workers.shutdownNow();
    }

    private static void awaitWorkers(ThreadPoolExecutor workers) {
        boolean interrupted = false;
        while (!workers.isTerminated()) {
            try {
                workers.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void recordState(State next) {
        state = next;
        pendingStates.add(next);
    }

    private void publishStates() {
        synchronized (lifecycle) {
            if (publishingStates) {
                return;
            }
            publishingStates = true;
        }
        while (true) {
            State next;
            synchronized (lifecycle) {
                next = pendingStates.poll();
                if (next == null) {
                    publishingStates = false;
                    return;
                }
            }
            for (Consumer<State> listener : listeners) {
                try {
                    listener.accept(next);
                } catch (RuntimeException e) {
                    LOGGER.log(System.Logger.Level.WARNING, "Lifecycle listener failed", e);
                }
            }
        }
    }

    private static void closeQuietly(Closeable resource) {
        try {
            resource.close();
        } catch (IOException e) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not close server resource", e);
        }
    }

    private static final class ServerRun {
        private final ServerSocket listener;
        private final ThreadPoolExecutor workers;
        private final Set<Socket> connections = new HashSet<>();
        private final CompletableFuture<Void> stopped = new CompletableFuture<>();

        private ServerRun(ServerSocket listener, ThreadPoolExecutor workers) {
            this.listener = listener;
            this.workers = workers;
        }
    }
}
