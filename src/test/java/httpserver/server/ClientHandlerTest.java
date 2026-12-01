package httpserver.server;

import httpserver.Handlers;
import httpserver.http.HttpMethod;
import httpserver.routing.Router;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientHandlerTest {
    @Test
    void gzipResponseKeepsItsBytesAndConnectionCanCarryAnotherRequest(@TempDir Path directory) throws IOException {
        byte[] contents = {1, 0, (byte) 0xff, 10};
        Path file = Files.write(directory.resolve("sample.bin"), contents);
        var router = new Router();
        var handlers = new Handlers();
        router.addRoute(HttpMethod.GET, "/file/{filename}", (request, parameters) -> {
            try {
                return handlers.getFileHandler(request, directory.resolve(parameters.get("filename")).toString());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });

        String requestLine = "GET /file/" + file.getFileName() + " HTTP/1.1\r\nHost: localhost\r\n";
        String requests = requestLine + "Connection: keep-alive\r\nAccept-Encoding: gzip\r\n\r\n"
                + requestLine + "Connection: close\r\n\r\n";
        var socket = new MemorySocket(requests);
        String clientIp = "127.0.0.1";
        HttpServer.IP_RATE_LIMITER_MAP.put(clientIp, new RateLimiter(20, 60_000));
        try {
            new ClientHandler(socket, router, clientIp).run();
        } finally {
            HttpServer.IP_RATE_LIMITER_MAP.remove(clientIp);
        }

        byte[] wire = socket.output.toByteArray();
        String wireText = new String(wire, StandardCharsets.ISO_8859_1);
        int firstBody = wireText.indexOf("\r\n\r\n") + 4;
        String firstHeader = wireText.substring(0, firstBody);
        assertTrue(firstHeader.startsWith("HTTP/1.1 200 OK\r\n"));
        assertTrue(firstHeader.contains("content-encoding: gzip\r\n"));
        var length = Pattern.compile("Content-Length: (\\d+)").matcher(firstHeader);
        assertTrue(length.find());
        int gzipLength = Integer.parseInt(length.group(1));
        try (var gzip = new GZIPInputStream(new ByteArrayInputStream(wire, firstBody, gzipLength))) {
            assertArrayEquals(contents, gzip.readAllBytes());
        }
        int secondBody = wireText.indexOf("\r\n\r\n", firstBody + gzipLength) + 4;
        String secondHeader = wireText.substring(firstBody + gzipLength, secondBody);
        assertTrue(secondHeader.startsWith("HTTP/1.1 200 OK\r\n"));
        assertTrue(secondHeader.contains("Connection: close\r\n"));
        assertArrayEquals(contents, new ByteArrayInputStream(wire, secondBody, wire.length - secondBody).readAllBytes());
        assertTrue(socket.closed);
    }

    private static final class MemorySocket extends Socket {
        private final ByteArrayInputStream input;
        private final ByteArrayOutputStream output = new ByteArrayOutputStream();
        private boolean closed;

        private MemorySocket(String requests) {
            input = new ByteArrayInputStream(requests.getBytes(StandardCharsets.US_ASCII));
        }

        @Override
        public InputStream getInputStream() {
            return input;
        }

        @Override
        public OutputStream getOutputStream() {
            return output;
        }

        @Override
        public void setSoTimeout(int timeout) {}

        @Override
        public void close() {
            closed = true;
        }
    }
}
