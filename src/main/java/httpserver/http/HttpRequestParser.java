package httpserver.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

public final class HttpRequestParser {
    private static final int MAX_LINE_BYTES = 8 * 1024;
    private static final int MAX_HEADER_BYTES = 64 * 1024;
    private static final int DEFAULT_MAX_BODY_BYTES = 16 * 1024 * 1024;

    private final int maxBodyBytes;

    public HttpRequestParser() {
        this(DEFAULT_MAX_BODY_BYTES);
    }

    public HttpRequestParser(int maxBodyBytes) {
        if (maxBodyBytes < 0) {
            throw new IllegalArgumentException("Body limit must be nonnegative");
        }
        this.maxBodyBytes = maxBodyBytes;
    }

    public Optional<HttpRequest> parse(InputStream input) throws IOException {
        String requestLine = readLine(input);
        if (requestLine == null) {
            return Optional.empty();
        }

        String[] parts = requestLine.split(" ", -1);
        if (parts.length != 3 || !HttpHeaders.isToken(parts[0])
                || !HttpRequest.isOriginTarget(parts[1]) || !HttpRequest.hasVersionSyntax(parts[2])) {
            throw badRequest("Invalid request line");
        }
        if (!parts[2].equals("HTTP/1.1")) {
            throw new HttpParseException(HttpStatus.HTTP_VERSION_NOT_SUPPORTED, "Expected HTTP/1.1");
        }

        HttpMethod method;
        try {
            method = HttpMethod.valueOf(parts[0]);
        } catch (IllegalArgumentException e) {
            throw new HttpParseException(HttpStatus.NOT_IMPLEMENTED, "Unsupported request method");
        }
        HttpHeaders headers = readHeaders(input);
        HttpBody body = readBody(input, headers);
        return Optional.of(new HttpRequest(method, parts[1], parts[2], headers, body));
    }

    private static HttpHeaders readHeaders(InputStream input) throws IOException {
        var builder = HttpHeaders.builder();
        int size = 0;
        String line;
        while ((line = readLine(input)) != null && !line.isEmpty()) {
            size += line.length() + 2;
            if (size > MAX_HEADER_BYTES) {
                throw badRequest("Header section is too large");
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw badRequest("Invalid header field");
            }
            try {
                String value = line.substring(colon + 1).replaceAll("^[ \\t]+|[ \\t]+$", "");
                builder.add(line.substring(0, colon), value);
            } catch (IllegalArgumentException e) {
                throw badRequest("Invalid header field");
            }
        }
        if (line == null) {
            throw badRequest("Incomplete header section");
        }
        HttpHeaders headers = builder.build();
        List<String> hosts = headers.values("Host");
        if (hosts.size() != 1 || hosts.get(0).isEmpty()) {
            throw badRequest("Expected one Host field");
        }
        return headers;
    }

    private HttpBody readBody(InputStream input, HttpHeaders headers) throws IOException {
        List<String> lengths = headers.values("Content-Length");
        if (headers.firstValue("Transfer-Encoding").isPresent()) {
            if (!lengths.isEmpty()) {
                throw badRequest("Conflicting body framing");
            }
            throw new HttpParseException(HttpStatus.NOT_IMPLEMENTED, "Transfer-Encoding is unsupported");
        }
        if (headers.firstValue("Expect").isPresent()) {
            throw new HttpParseException(HttpStatus.EXPECTATION_FAILED, "Request expectation is unsupported");
        }
        if (lengths.isEmpty()) {
            return HttpBody.empty();
        }
        if (lengths.size() != 1 || !lengths.get(0).matches("[0-9]+")) {
            throw badRequest("Invalid Content-Length");
        }

        int length;
        try {
            length = Integer.parseInt(lengths.get(0));
        } catch (NumberFormatException e) {
            throw tooLarge();
        }
        if (length > maxBodyBytes) {
            throw tooLarge();
        }

        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) {
            throw badRequest("Incomplete request body");
        }
        return bytes.length == 0 ? HttpBody.empty() : HttpBody.of(bytes);
    }

    private static String readLine(InputStream input) throws IOException {
        var bytes = new ByteArrayOutputStream();
        int next;
        while ((next = input.read()) != -1) {
            if (next == '\r' && input.read() == '\n') {
                return bytes.toString(StandardCharsets.ISO_8859_1);
            }
            if (next == '\r' || next == '\n') {
                throw badRequest("Expected CRLF line ending");
            }
            if (bytes.size() == MAX_LINE_BYTES) {
                throw badRequest("HTTP line is too long");
            }
            bytes.write(next);
        }
        if (bytes.size() > 0) {
            throw badRequest("Incomplete HTTP line");
        }
        return null;
    }

    private static HttpParseException badRequest(String message) {
        return new HttpParseException(HttpStatus.BAD_REQUEST, message);
    }

    private static HttpParseException tooLarge() {
        return new HttpParseException(HttpStatus.CONTENT_TOO_LARGE, "Request body is too large");
    }
}
