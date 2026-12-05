package httpserver.server;

import httpserver.http.HttpResponse;
import httpserver.logging.LoggerService;
import httpserver.routing.Router;

import java.io.Closeable;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import java.util.concurrent.atomic.AtomicLong;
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
    // Each listener stores the last transition recorded before it registered.
    private final Map<Consumer<State>, Long> listeners = new LinkedHashMap<>();
    private final Queue<Transition> pendingTransitions = new ArrayDeque<>();
    private final List<Consumer<RequestEvent>> requestListeners = new CopyOnWriteArrayList<>();

    private volatile State state = State.STOPPED;
    private ServerRun currentRun;
    private boolean publishingStates;
    private long transitionNumber;

    /** Creates a server that routes requests and applies the default per-IP rate limit. */
    public HttpServer(int port, Router router) {
        this(port, new RateLimitingHandler(new RoutingHandler(router), new RateLimiter(20, Duration.ofMinutes(1))));
    }

    /** Creates a server with a custom handler and the default worker and queue sizes. */
    public HttpServer(int port, RequestHandler handler) {
        this(port, handler, DEFAULT_WORKERS, DEFAULT_QUEUE_CAPACITY);
    }

    /** Creates a server with a custom handler, worker count, and connection queue capacity. */
    public HttpServer(int port, RequestHandler handler, int workerCount, int queueCapacity) {
        if (port < 0 || port > 65_535 || workerCount <= 0 || queueCapacity <= 0) {
            throw new IllegalArgumentException("Expected a valid port and positive worker and queue sizes");
        }
        this.port = port;
        this.handler = Objects.requireNonNull(handler);
        this.workerCount = workerCount;
        this.queueCapacity = queueCapacity;
    }

    /** Binds the listening socket and starts accepting connections in the background. */
    public void start() throws IOException {
        LoggerService.initialize();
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

    /** Starts shutdown and returns a stage that completes once the workers have stopped. */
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

    /** Returns the current server lifecycle state. */
    public State state() {
        return state;
    }

    /** Checks whether the server is accepting connections. */
    public boolean isRunning() {
        return state == State.RUNNING;
    }

    /** Returns the bound port while the server is running, including an OS-assigned port. */
    public int localPort() {
        synchronized (lifecycle) {
            if (state != State.RUNNING) {
                throw new IllegalStateException("The server is not running");
            }
            return currentRun.listener.getLocalPort();
        }
    }

    /** Takes a snapshot of worker utilization and handled requests. */
    public Metrics metrics() {
        synchronized (lifecycle) {
            ServerRun run = currentRun;
            if (run == null) {
                return new Metrics(state, port, 0, workerCount, 0, queueCapacity, 0, 0, 0);
            }
            return new Metrics(state, run.listener.getLocalPort(), run.workers.getActiveCount(),
                    workerCount, run.workers.getQueue().size(), queueCapacity,
                    run.requests.get(), run.rejected.get(),
                    TimeUnit.NANOSECONDS.toMillis(Math.max(0, System.nanoTime() - run.startedAtNanos)));
        }
    }

    /** Registers an observer of responses produced by this server. */
    public void addRequestListener(Consumer<RequestEvent> listener) {
        requestListeners.add(Objects.requireNonNull(listener));
    }

    /** Unregisters a response observer. */
    public void removeRequestListener(Consumer<RequestEvent> listener) {
        requestListeners.remove(listener);
    }

    public record Metrics(State state, int port, int busyWorkers, int maxWorkers,
                          int queuedConnections, int queueCapacity, long requests,
                          long rejectedConnections, long uptimeMillis) {}

    public record RequestEvent(Instant time, String clientIp, String method, String target,
                               int status, long durationMillis) {}

    /** Registers a callback for subsequent lifecycle transitions. */
    public void addLifecycleListener(Consumer<State> listener) {
        synchronized (lifecycle) {
            listeners.putIfAbsent(Objects.requireNonNull(listener), transitionNumber);
        }
    }

    /** Unregisters a lifecycle callback. */
    public void removeLifecycleListener(Consumer<State> listener) {
        synchronized (lifecycle) {
            listeners.remove(listener);
        }
    }

    /** Accepts sockets and submits them to workers, then finishes shutdown when the loop exits. */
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

    /** Queues an accepted socket or closes it if the server is stopping or its queue is full. */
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
                run.rejected.incrementAndGet();
                run.connections.remove(socket);
                closeQuietly(socket);
            }
        }
    }

    /** Runs the connection handler and removes the socket from the active run when it ends. */
    private void handleConnection(ServerRun run, Socket socket) {
        try {
            String clientIp = socket.getInetAddress().getHostAddress();
            RequestHandler measured = (request, ip) -> {
                long started = System.nanoTime();
                HttpResponse response = handler.handle(request, ip);
                run.requests.incrementAndGet();
                var event = new RequestEvent(Instant.now(), clientIp, request.method().name(),
                        request.target(), response.status().code(),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
                for (Consumer<RequestEvent> listener : requestListeners) {
                    try {
                        listener.accept(event);
                    } catch (RuntimeException e) {
                        LOGGER.log(System.Logger.Level.WARNING, "Request listener failed", e);
                    }
                }
                return response;
            };
            new ClientHandler(socket, measured, clientIp).run();
        } finally {
            synchronized (lifecycle) {
                run.connections.remove(socket);
            }
        }
    }

    /** Closes the listener and tracked sockets, then stops the worker pool. */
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

    /** Waits for the worker pool to terminate and restores the current thread's interrupt flag. */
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

    /** Updates the lifecycle state and queues it for listener notification. */
    private void recordState(State next) {
        state = next;
        pendingTransitions.add(new Transition(next, ++transitionNumber));
    }

    /** Delivers queued lifecycle transitions in order and logs failures from individual listeners. */
    private void publishStates() {
        synchronized (lifecycle) {
            if (publishingStates) {
                return;
            }
            publishingStates = true;
        }
        while (true) {
            Transition next;
            List<Consumer<State>> recipients;
            synchronized (lifecycle) {
                next = pendingTransitions.poll();
                if (next == null) {
                    publishingStates = false;
                    return;
                }
                recipients = listeners.entrySet().stream()
                        .filter(entry -> entry.getValue() < next.number())
                        .map(Map.Entry::getKey)
                        .toList();
            }
            for (Consumer<State> listener : recipients) {
                try {
                    listener.accept(next.state());
                } catch (RuntimeException e) {
                    LOGGER.log(System.Logger.Level.WARNING, "Lifecycle listener failed", e);
                }
            }
        }
    }

    /** Closes a server resource and logs any I/O failure. */
    private static void closeQuietly(Closeable resource) {
        try {
            resource.close();
        } catch (IOException e) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not close server resource", e);
        }
    }

    private record Transition(State state, long number) {}

    private static final class ServerRun {
        private final ServerSocket listener;
        private final ThreadPoolExecutor workers;
        private final Set<Socket> connections = new HashSet<>();
        private final CompletableFuture<Void> stopped = new CompletableFuture<>();
        private final AtomicLong requests = new AtomicLong();
        private final AtomicLong rejected = new AtomicLong();
        private final long startedAtNanos = System.nanoTime();

        /** Groups the listening socket and worker pool for one server run. */
        private ServerRun(ServerSocket listener, ThreadPoolExecutor workers) {
            this.listener = listener;
            this.workers = workers;
        }
    }
}
