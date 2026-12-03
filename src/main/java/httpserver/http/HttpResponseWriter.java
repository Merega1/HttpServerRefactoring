package httpserver.http;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class HttpResponseWriter {
    /** Writes and flushes an HTTP/1.1 response using its existing connection headers. */
    public void write(HttpResponse response, OutputStream output) throws IOException {
        write(response, output, false);
    }

    /** Writes the response, adds Content-Length for statuses that permit a body, and signals connection closure when requested. */
    public void write(HttpResponse response, OutputStream output, boolean closeConnection) throws IOException {
        HttpStatus status = response.status();
        var head = new StringBuilder("HTTP/1.1 ")
                .append(status.code()).append(' ').append(status.reasonPhrase()).append("\r\n");
        response.headers().asMap().forEach((name, values) -> {
            if (!closeConnection || !name.equals("connection")) {
                values.forEach(value -> head.append(name).append(": ").append(value).append("\r\n"));
            }
        });
        if (closeConnection) {
            head.append("Connection: close\r\n");
        }
        if (status.allowsBody()) {
            head.append("Content-Length: ").append(response.body().length()).append("\r\n");
        }

        head.append("\r\n");
        output.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (status.allowsBody()) {
            output.write(response.body().bytes());
        }
        output.flush();
    }
}
