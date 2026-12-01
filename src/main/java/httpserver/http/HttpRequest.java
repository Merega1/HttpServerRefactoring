package httpserver.http;

import java.util.Objects;
import java.util.regex.Pattern;

public record HttpRequest(HttpMethod method, String target, String version, HttpHeaders headers, HttpBody body) {
    private static final Pattern VERSION = Pattern.compile("HTTP/[0-9]\\.[0-9]");

    public HttpRequest {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(headers, "headers");
        Objects.requireNonNull(body, "body");
        if (!isOriginTarget(target)) {
            throw new IllegalArgumentException("Expected an origin-form request target");
        }
        if (!hasVersionSyntax(version)) {
            throw new IllegalArgumentException("Invalid HTTP version");
        }
    }

    public static Builder builder(HttpMethod method, String target, String version) {
        return new Builder(method, target, version);
    }

    static boolean hasVersionSyntax(String version) {
        return VERSION.matcher(version).matches();
    }

    static boolean isOriginTarget(String target) {
        return target.startsWith("/")
                && target.chars().allMatch(c -> c > ' ' && c <= '~' && c != '#' && c != '\\');
    }

    public static final class Builder {
        private final HttpMethod method;
        private final String target;
        private final String version;
        private final HttpHeaders.Builder headers = HttpHeaders.builder();
        private HttpBody body = HttpBody.empty();

        private Builder(HttpMethod method, String target, String version) {
            this.method = method;
            this.target = target;
            this.version = version;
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

        public HttpRequest build() {
            return new HttpRequest(method, target, version, headers.build(), body);
        }
    }
}
