package httpserver.http;

import java.io.IOException;

public final class HttpParseException extends IOException {
    private final HttpStatus status;

    /** Records the HTTP error status and a short description of the parse failure. */
    HttpParseException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    /** Returns the status to send in the error response. */
    public HttpStatus status() {
        return status;
    }
}
