package httpserver.http;

import java.util.Objects;

public record HttpResponse(HttpStatus status, HttpHeaders headers, HttpBody body) {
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

    public static Builder builder(HttpStatus status) {
        return new Builder(status);
    }

    public static final class Builder {
        private final HttpStatus status;
        private final HttpHeaders.Builder headers = HttpHeaders.builder();
        private HttpBody body = HttpBody.empty();

        private Builder(HttpStatus status) {
            this.status = Objects.requireNonNull(status, "status");
        }

        public Builder header(String name, String value) {
            headers.add(name, value);
            return this;
        }

        public Builder text(String text) {
            body = HttpBody.utf8(text);
            return this;
        }

        public Builder body(byte[] bytes) {
            body = HttpBody.of(bytes);
            return this;
        }

        public HttpResponse build() {
            return new HttpResponse(status, headers.build(), body);
        }
    }
}
