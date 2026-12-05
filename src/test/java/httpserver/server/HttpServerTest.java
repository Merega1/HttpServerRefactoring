package httpserver.server;

import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpServerTest {
    private static final String GET = "GET /test HTTP/1.1\r\nHost: localhost\r\n";

    @Test
    void startsStopsRestartsAndPublishesEachTransition() throws Exception {
        var server = new HttpServer(0, (request, ip) -> HttpResponse.builder(HttpStatus.OK).text("ready").build());
        var transitions = new LinkedBlockingQueue<HttpServer.State>();
        server.addLifecycleListener(transitions::add);
        try {
            for (int run = 0; run < 2; run++) {
                server.start();
                assertTrue(server.isRunning());
                assertEquals(HttpServer.State.RUNNING, transitions.poll(5, TimeUnit.SECONDS));
                int port = server.localPort();
                server.start();
                assertEquals(port, server.localPort());
                assertTrue(exchange(port).endsWith("\r\n\r\nready"));

                stop(server);
                assertEquals(HttpServer.State.STOPPED, server.state());
                assertEquals(HttpServer.State.STOPPING, transitions.poll(5, TimeUnit.SECONDS));
                assertEquals(HttpServer.State.STOPPED, transitions.poll(5, TimeUnit.SECONDS));
                assertTrue(transitions.isEmpty());
            }
        } finally {
            stop(server);
        }
    }

    @Test
    void listenerChangesApplyToAnUndeliveredShutdownTransition() throws Exception {
        var server = new HttpServer(0, (request, ip) -> HttpResponse.builder(HttpStatus.OK).build());
        var removedSawStopping = new AtomicBoolean();
        var addedTransitions = new LinkedBlockingQueue<HttpServer.State>();
        var firstRun = new AtomicBoolean(true);
        var stoppedDispatched = new CountDownLatch(1);
        Consumer<HttpServer.State> removed = state -> {
            if (state == HttpServer.State.STOPPING) {
                removedSawStopping.set(true);
            }
        };
        server.addLifecycleListener(removed);
        server.addLifecycleListener(state -> {
            if (state == HttpServer.State.RUNNING && firstRun.getAndSet(false)) {
                server.stop();
                server.removeLifecycleListener(removed);
                server.addLifecycleListener(next -> {
                    if (next != HttpServer.State.STOPPED) {
                        addedTransitions.add(next);
                    }
                });
            } else if (state == HttpServer.State.STOPPED) {
                stoppedDispatched.countDown();
            }
        });

        try {
            server.start();
            assertTrue(stoppedDispatched.await(5, TimeUnit.SECONDS));
            assertFalse(removedSawStopping.get(), "Removed listener received the queued STOPPING transition");
            assertTrue(addedTransitions.isEmpty(), "New listener received a transition from before registration");

            server.start();
            assertEquals(HttpServer.State.RUNNING, addedTransitions.poll(5, TimeUnit.SECONDS));
        } finally {
            stop(server);
        }
    }

    @Test
    void failedBindLeavesTheServerStopped() throws Exception {
        try (var occupied = new ServerSocket(0)) {
            var server = new HttpServer(occupied.getLocalPort(),
                    (request, ip) -> HttpResponse.builder(HttpStatus.OK).build());
            try {
                assertThrows(IOException.class, server::start);
                assertEquals(HttpServer.State.STOPPED, server.state());
            } finally {
                stop(server);
            }
        }
    }

    @Test
    void shutdownClosesAnIdlePersistentConnection() throws Exception {
        var server = new HttpServer(0, (request, ip) -> HttpResponse.builder(HttpStatus.OK).build());
        server.start();
        try (Socket socket = connect(server.localPort())) {
            send(socket, GET + "\r\n");
            String expected = "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n";
            assertEquals(expected, new String(socket.getInputStream().readNBytes(expected.length()),
                    StandardCharsets.US_ASCII));

            stop(server);

            assertEquals(-1, socket.getInputStream().read());
        } finally {
            stop(server);
        }
    }

    @Test
    void separateConnectionsFromTheSameAddressShareOneAllowance() throws Exception {
        var calls = new AtomicInteger();
        RequestHandler route = (request, ip) -> {
            calls.incrementAndGet();
            return HttpResponse.builder(HttpStatus.OK).build();
        };
        var limiter = new RateLimiter(1, Duration.ofMinutes(1), () -> 0);
        var server = new HttpServer(0, new RateLimitingHandler(route, limiter));
        server.start();
        try {
            assertTrue(exchange(server.localPort()).startsWith("HTTP/1.1 200 OK\r\n"));
            assertTrue(exchange(server.localPort()).startsWith("HTTP/1.1 429 Too Many Requests\r\n"));
            assertEquals(1, calls.get());
        } finally {
            stop(server);
        }
    }

    @Test
    void aFullWorkerQueueClosesExcessConnections() throws Exception {
        var handling = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var server = new HttpServer(0, (request, ip) -> {
            handling.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return HttpResponse.builder(HttpStatus.OK).build();
        }, 1, 1);
        server.start();
        try (Socket active = connect(server.localPort())) {
            send(active, GET + "\r\n");
            assertTrue(handling.await(5, TimeUnit.SECONDS));

            try (Socket queued = connect(server.localPort()); Socket rejected = connect(server.localPort())) {
                assertEquals(-1, rejected.getInputStream().read());
                stop(server);
                assertEquals(-1, queued.getInputStream().read());
            }
        } finally {
            release.countDown();
            stop(server);
        }
    }

    private static void stop(HttpServer server) throws Exception {
        server.stop().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    private static String exchange(int port) throws IOException {
        try (Socket socket = connect(port)) {
            send(socket, GET + "Connection: close\r\n\r\n");
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
        }
    }

    private static Socket connect(int port) throws IOException {
        var socket = new Socket();
        try {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 5_000);
            socket.setSoTimeout(5_000);
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    private static void send(Socket socket, String request) throws IOException {
        socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
    }
}
