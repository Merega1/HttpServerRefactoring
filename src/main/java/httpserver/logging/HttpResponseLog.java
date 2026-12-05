package httpserver.logging;

import httpserver.http.HttpResponse;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable Value Object capturing an outgoing HTTP response audit entry.
 *
 * <p>Refactoring summary:
 * <ul>
 *   <li><b>Immutable Value Object Pattern:</b> Marked the class and all fields {@code final} and
 *       implemented {@link #equals(Object)}, {@link #hashCode()}, and {@link #toString()}.</li>
 *   <li><b>Eliminated Invalid Object State:</b> Removed the dead no-arg constructor (which left
 *       all fields {@code null}/{@code 0}) and added fail-fast validation for {@code responseId},
 *       {@code requestId}, {@code clientIpAddress}, {@code processingTime}, and
 *       {@code httpResponse}.</li>
 *   <li><b>Static Factory Methods &amp; Type-Safe Duration:</b> Added {@link #of(HttpRequestLog, Duration, HttpResponse)}
 *       (eliminating Data Clump duplication of {@code requestId}/{@code ipAddress} at call sites),
 *       {@link #of(String, String, Duration, HttpResponse)}, and an explicit-{@code responseId}
 *       constructor for deterministic testing.</li>
 *   <li><b>Typo Fixes &amp; Backward Compatibility (Open/Closed Principle):</b> Fixed
 *       {@code clientIpAddresse} &rarr; {@link #getClientIpAddress()} and {@code resoureceSize}
 *       &rarr; {@link #getResourceSize()}, while retaining {@link #getClientIpAddresse()} and
 *       {@link #getResoureceSize()} as delegating aliases.</li>
 * </ul>
 */
public final class HttpResponseLog {
    private final String responseId;
    private final String requestId;
    private final String clientIpAddress;
    private final long processingTime;
    private final HttpResponse httpResponse;
    private final int resourceSize;

    public HttpResponseLog(
            String requestId,
            String clientIpAddress,
            long processingTime,
            HttpResponse httpResponse) {
        this(UUID.randomUUID().toString(), requestId, clientIpAddress, processingTime, httpResponse);
    }

    /**
     * Explicit-{@code responseId} constructor enabling deterministic unit testing.
     */
    public HttpResponseLog(
            String responseId,
            String requestId,
            String clientIpAddress,
            long processingTime,
            HttpResponse httpResponse) {
        this.responseId = requireNonBlank(responseId, "responseId");
        this.requestId = requireNonBlank(requestId, "requestId");
        this.clientIpAddress = requireNonBlank(clientIpAddress, "clientIpAddress");
        if (processingTime < 0) {
            throw new IllegalArgumentException("processingTime must be non-negative: " + processingTime);
        }
        this.processingTime = processingTime;
        this.httpResponse = Objects.requireNonNull(httpResponse, "httpResponse");
        this.resourceSize = httpResponse.body().length();
    }

    /**
     * Static Factory Method deriving correlation ID and client IP directly from {@link HttpRequestLog}.
     */
    public static HttpResponseLog of(
            HttpRequestLog requestLog,
            Duration processingTime,
            HttpResponse httpResponse) {
        Objects.requireNonNull(requestLog, "requestLog");
        return of(requestLog.getRequestId(), requestLog.getIpAddress(), processingTime, httpResponse);
    }

    /**
     * Static Factory Method accepting a type-safe {@link Duration}.
     */
    public static HttpResponseLog of(
            String requestId,
            String clientIpAddress,
            Duration processingTime,
            HttpResponse httpResponse) {
        Objects.requireNonNull(processingTime, "processingTime");
        return new HttpResponseLog(requestId, clientIpAddress, processingTime.toMillis(), httpResponse);
    }

    public String getResponseId() {
        return responseId;
    }

    public String getRequestId() {
        return requestId;
    }

    public String getClientIpAddress() {
        return clientIpAddress;
    }

    /**
     * Legacy misspelled getter retained for backward compatibility;
     * delegates to {@link #getClientIpAddress()}.
     */
    public String getClientIpAddresse() {
        return getClientIpAddress();
    }

    public long getProcessingTime() {
        return processingTime;
    }

    public Duration processingTimeDuration() {
        return Duration.ofMillis(processingTime);
    }

    public HttpResponse getHttpResponse() {
        return httpResponse;
    }

    public int getResourceSize() {
        return resourceSize;
    }

    /**
     * Legacy misspelled getter retained for backward compatibility;
     * delegates to {@link #getResourceSize()}.
     */
    public int getResoureceSize() {
        return getResourceSize();
    }

    public int statusCode() {
        return httpResponse.status().code();
    }

    public String reasonPhrase() {
        return httpResponse.status().reasonPhrase();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof HttpResponseLog that
                && processingTime == that.processingTime
                && resourceSize == that.resourceSize
                && responseId.equals(that.responseId)
                && requestId.equals(that.requestId)
                && clientIpAddress.equals(that.clientIpAddress)
                && httpResponse.equals(that.httpResponse);
    }

    @Override
    public int hashCode() {
        return Objects.hash(responseId, requestId, clientIpAddress, processingTime, httpResponse, resourceSize);
    }

    @Override
    public String toString() {
        return "HttpResponseLog[responseId=" + responseId
                + ", requestId=" + requestId
                + ", clientIpAddress=" + clientIpAddress
                + ", status=" + statusCode()
                + ", processingTimeMs=" + processingTime
                + ", resourceSize=" + resourceSize + "]";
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
