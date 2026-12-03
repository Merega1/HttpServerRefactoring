package httpserver.http;

import java.util.Objects;

public record HttpResponse(HttpStatus status, HttpHeaders headers, HttpBody body) {
    /** Validates required fields, reserves framing headers for the writer, and checks whether the status permits a body. */
    public HttpResponse {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(headers, "headers");
        Objects.requireNonNull(body, "body");
        if (headers.firstValue("Content-Length").isPresent() || headers.firstValue("Transfer-Encoding").isPresent()) {
            throw new IllegalArgumentException("The response writer owns body framing");
        }
        if (!status.allowsBody() && body.length() != 0) {
            throw new IllegalArgumentException("The response status forbids a body");
        }
    }

    /** Starts a response builder with the required status. */
    public static Builder builder(HttpStatus status) {
        return new Builder(status);
    }

    public static final class Builder {
        private final HttpStatus status;
        private final HttpHeaders.Builder headers = HttpHeaders.builder();
        private HttpBody body = HttpBody.empty();

        /** Stores the required response status before headers and body are added. */
        private Builder(HttpStatus status) {
            this.status = Objects.requireNonNull(status, "status");
        }

        /** Appends a validated header to the response. */
        public Builder header(String name, String value) {
            headers.add(name, value);
            return this;
        }

        /** Replaces the response body with UTF-8 text. */
        public Builder text(String text) {
            body = HttpBody.utf8(text);
            return this;
        }

        /** Replaces the response body with a copy of the supplied bytes. */
        public Builder body(byte[] bytes) {
            body = HttpBody.of(bytes);
            return this;
        }

        /** Creates an immutable response from the current builder values. */
        public HttpResponse build() {
            return new HttpResponse(status, headers.build(), body);
        }
    }
}
