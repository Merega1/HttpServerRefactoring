package httpserver.logging;

import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable Value Object capturing an incoming HTTP request audit entry.
 *
 * <p>Refactoring summary:
 * <ul>
 *   <li><b>Immutable Value Object Pattern:</b> Marked all fields {@code private final} and
 *       implemented value-based {@link #equals(Object)}, {@link #hashCode()}, and
 *       {@link #toString()}.</li>
 *   <li><b>Eliminated Invalid Object State:</b> Removed the dead no-arg constructor (which left
 *       all fields {@code null}/{@code 0}) and added fail-fast validation for {@code requestId},
 *       {@code httpRequest}, {@code ipAddress}, and {@code timestamp}.</li>
 *   <li><b>Static Factory Methods &amp; Testability:</b> Added {@link #of(HttpRequest, String, Instant)},
 *       {@link #capture(HttpRequest, String)}, and an explicit-{@code requestId} constructor for
 *       deterministic unit testing.</li>
 *   <li><b>Typo Fix &amp; Backward Compatibility:</b> Corrected {@code ipAddresse} to
 *       {@link #getIpAddress()} while keeping {@link #getIpAddresse()} as a delegating alias so
 *       {@code LoggerService} continues compiling unchanged (Open/Closed Principle).</li>
 * </ul>
 */
public final class HttpRequestLog {
    private final String requestId;
    private final String ipAddress;
    private final long timestamp;
    private final HttpRequest httpRequest;

    public HttpRequestLog(HttpRequest httpRequest, String ipAddress, long timestamp) {
        this(UUID.randomUUID().toString(), httpRequest, ipAddress, timestamp);
    }

    /**
     * Explicit-{@code requestId} constructor enabling deterministic unit testing and correlation.
     */
    public HttpRequestLog(String requestId, HttpRequest httpRequest, String ipAddress, long timestamp) {
        this.requestId = requireNonBlank(requestId, "requestId");
        this.httpRequest = Objects.requireNonNull(httpRequest, "httpRequest");
        this.ipAddress = requireNonBlank(ipAddress, "ipAddress");
        if (timestamp < 0) {
            throw new IllegalArgumentException("timestamp must be non-negative: " + timestamp);
        }
        this.timestamp = timestamp;
    }

    /**
     * Static Factory Method accepting type-safe {@link Instant} instead of raw epoch millis.
     */
    public static HttpRequestLog of(HttpRequest httpRequest, String ipAddress, Instant timestamp) {
        Objects.requireNonNull(timestamp, "timestamp");
        return new HttpRequestLog(httpRequest, ipAddress, timestamp.toEpochMilli());
    }

    /**
     * Static Factory Method capturing the current wall-clock timestamp.
     */
    public static HttpRequestLog capture(HttpRequest httpRequest, String ipAddress) {
        return new HttpRequestLog(httpRequest, ipAddress, System.currentTimeMillis());
    }

    public String getRequestId() {
        return requestId;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    /**
     * Legacy misspelled getter retained for compatibility with {@link LoggerService};
     * delegates to {@link #getIpAddress()}.
     */
    public String getIpAddresse() {
        return getIpAddress();
    }

    public long getTimestamp() {
        return timestamp;
    }

    public Instant timestampInstant() {
        return Instant.ofEpochMilli(timestamp);
    }

    public HttpRequest getHttpRequest() {
        return httpRequest;
    }

    public HttpMethod method() {
        return httpRequest.method();
    }

    public String target() {
        return httpRequest.target();
    }

    public int bodySize() {
        return httpRequest.body().length();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof HttpRequestLog that
                && timestamp == that.timestamp
                && requestId.equals(that.requestId)
                && ipAddress.equals(that.ipAddress)
                && httpRequest.equals(that.httpRequest);
    }

    @Override
    public int hashCode() {
        return Objects.hash(requestId, ipAddress, timestamp, httpRequest);
    }

    @Override
    public String toString() {
        return "HttpRequestLog[requestId=" + requestId
                + ", ipAddress=" + ipAddress
                + ", timestamp=" + timestamp
                + ", method=" + httpRequest.method()
                + ", target=" + httpRequest.target() + "]";
    }

    private static String requireNonBlank(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName);
        String trimmed = value.strip();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return trimmed;
    }
}
