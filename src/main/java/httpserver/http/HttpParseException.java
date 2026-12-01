package httpserver.http;

import java.io.IOException;

public final class HttpParseException extends IOException {
    private final HttpStatus status;

    HttpParseException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
