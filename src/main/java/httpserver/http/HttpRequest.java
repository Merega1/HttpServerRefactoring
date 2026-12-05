package httpserver.http;

import java.util.Objects;
import java.util.regex.Pattern;

public record HttpRequest(HttpMethod method, String target, String version, HttpHeaders headers, HttpBody body) {
    private static final Pattern VERSION = Pattern.compile("HTTP/[0-9]\\.[0-9]");

    /** Creates an immutable request after checking its required fields, target, and version syntax. */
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

    /** Starts a request builder with its method, target, and version. */
    public static Builder builder(HttpMethod method, String target, String version) {
        return new Builder(method, target, version);
    }

    /** Checks the version format, such as {@code HTTP/1.1}. */
    static boolean hasVersionSyntax(String version) {
        return VERSION.matcher(version).matches();
    }

    /** Checks that a non-null target starts with a slash and uses the supported characters. */
    public static boolean isOriginTarget(String target) {
        return target.startsWith("/")
                && target.chars().allMatch(c -> c > ' ' && c <= '~' && c != '#' && c != '\\');
    }

    public static final class Builder {
        private final HttpMethod method;
        private final String target;
        private final String version;
        private final HttpHeaders.Builder headers = HttpHeaders.builder();
        private HttpBody body = HttpBody.empty();

        /** Stores the three request-line fields before headers and body are added. */
        private Builder(HttpMethod method, String target, String version) {
            this.method = method;
            this.target = target;
            this.version = version;
        }

        /** Appends a validated header to the request. */
        public Builder header(String name, String value) {
            headers.add(name, value);
            return this;
        }

        /** Replaces the request body with UTF-8 text. */
        public Builder text(String text) {
            body = HttpBody.utf8(text);
            return this;
        }

        /** Replaces the request body with a copy of the supplied bytes. */
        public Builder body(byte[] bytes) {
            body = HttpBody.of(bytes);
            return this;
        }

        /** Creates an immutable request from the current builder values. */
        public HttpRequest build() {
            return new HttpRequest(method, target, version, headers.build(), body);
        }
    }
}
