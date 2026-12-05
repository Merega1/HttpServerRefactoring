package httpserver.ui;

import httpserver.http.HttpHeaders;
import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/** Small HTTP/1.1 client for the project's GET, POST, and UPDATE methods. */
final class WorkbenchHttpClient {
    private static final int MAX_RESPONSE = 16 * 1024 * 1024;
    private static final int MAX_LINE = 8 * 1024;

    record Header(String name, String value) {}
    record Result(int status, String reason, List<Header> headers, String body,
                  int bodyBytes, long elapsedMillis) {}

    private WorkbenchHttpClient() {}

    /** Exchanges one request and explicitly closes the socket so idle clients do not occupy workers. */
    static Result send(String address, HttpMethod method, String target, List<Header> headers, String body)
            throws IOException {
        if (!HttpRequest.isOriginTarget(target) || !StandardCharsets.US_ASCII.newEncoder().canEncode(target)) {
            throw new IllegalArgumentException("Enter an ASCII path beginning with /");
        }
        URI endpoint = URI.create(address);
        byte[] content = body.getBytes(StandardCharsets.UTF_8);
        var checked = HttpHeaders.builder();
        for (Header header : headers) {
            String name = header.name().trim();
            if (name.isEmpty() && header.value().isBlank()) continue;
            if (name.equalsIgnoreCase("Host") || name.equalsIgnoreCase("Content-Length")
                    || name.equalsIgnoreCase("Connection") || name.equalsIgnoreCase("Transfer-Encoding")) {
                throw new IllegalArgumentException(name + " is managed by the client");
            }
            checked.add(name, header.value());
        }
        long start = System.nanoTime();
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress(endpoint.getHost(), endpoint.getPort()), 4_000);
            socket.setSoTimeout(10_000);
            var output = socket.getOutputStream();
            var head = new StringBuilder(method.name()).append(' ').append(target).append(" HTTP/1.1\r\n")
                    .append("Host: ").append(endpoint.getHost()).append(':').append(endpoint.getPort()).append("\r\n")
                    .append("Connection: close\r\n");
            checked.build().asMap().forEach((name, values) ->
                    values.forEach(value -> head.append(name).append(": ").append(value).append("\r\n")));
            if (content.length > 0) {
                if (checked.build().firstValue("Content-Type").isEmpty()) {
                    head.append("Content-Type: text/plain; charset=UTF-8\r\n");
                }
                head.append("Content-Length: ").append(content.length).append("\r\n");
            }
            head.append("\r\n");
            output.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
            output.write(content);
            output.flush();

            var input = new BufferedInputStream(socket.getInputStream());
            String statusLine = readLine(input);
            if (statusLine == null || !statusLine.matches("HTTP/1\\.[01] [0-9]{3} .*")) {
                throw new IOException("Invalid HTTP response status line");
            }
            int status = Integer.parseInt(statusLine.substring(9, 12));
            String reason = statusLine.substring(13);
            var responseHeaders = new ArrayList<Header>();
            int headerBytes = 0;
            String line;
            while ((line = readLine(input)) != null && !line.isEmpty()) {
                headerBytes += line.length() + 2;
                if (headerBytes > 64 * 1024 || line.indexOf(':') <= 0) {
                    throw new IOException("Invalid response headers");
                }
                responseHeaders.add(new Header(line.substring(0, line.indexOf(':')),
                        line.substring(line.indexOf(':') + 1).trim()));
            }
            if (line == null) throw new IOException("Incomplete HTTP response");
            String length = responseHeaders.stream().filter(h -> h.name().equalsIgnoreCase("Content-Length"))
                    .map(Header::value).findFirst().orElse(null);
            byte[] raw;
            if (status == 204 || status == 304 || status / 100 == 1) {
                raw = new byte[0];
            } else if (length != null) {
                int size;
                try { size = Integer.parseInt(length); }
                catch (NumberFormatException error) { throw new IOException("Invalid response length", error); }
                if (size < 0 || size > MAX_RESPONSE) throw new IOException("Response exceeds 16 MiB");
                raw = input.readNBytes(size);
                if (raw.length < size) throw new IOException("Incomplete HTTP response body");
            } else {
                raw = input.readNBytes(MAX_RESPONSE + 1);
                if (raw.length > MAX_RESPONSE) throw new IOException("Response exceeds 16 MiB");
            }
            byte[] display = raw;
            if (responseHeaders.stream().anyMatch(h -> h.name().equalsIgnoreCase("Content-Encoding")
                    && h.value().toLowerCase(Locale.ROOT).equals("gzip"))) {
                try (var gzip = new GZIPInputStream(new java.io.ByteArrayInputStream(raw))) {
                    display = gzip.readNBytes(MAX_RESPONSE + 1);
                }
                if (display.length > MAX_RESPONSE) throw new IOException("Decompressed response exceeds 16 MiB");
            }
            return new Result(status, reason, List.copyOf(responseHeaders),
                    new String(display, StandardCharsets.UTF_8), raw.length,
                    java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        }
    }

    private static String readLine(BufferedInputStream input) throws IOException {
        var line = new ByteArrayOutputStream();
        int next;
        while ((next = input.read()) != -1) {
            if (next == '\r') {
                if (input.read() != '\n') throw new IOException("Invalid response line ending");
                return line.toString(StandardCharsets.ISO_8859_1);
            }
            if (next == '\n' || line.size() >= MAX_LINE) throw new IOException("Invalid HTTP response line");
            line.write(next);
        }
        if (line.size() > 0) throw new IOException("Incomplete HTTP response line");
        return null;
    }
}
