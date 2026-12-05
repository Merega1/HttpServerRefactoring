package httpserver.logging;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Structured JSON audit logger for HTTP request/response exchanges.
 *
 * <p>
 * Refactoring summary:
 * <ul>
 * <li><b>Dependency Inversion &amp; Strategy Pattern ({@link LogSink}):</b>
 * Converted from a
 * static-only Log4j2 wrapper into an instantiable service accepting an injected
 * {@link LogSink}
 * (with {@link #DEFAULT} bridging to Log4j2 and {@link #logRequestAndResponse}
 * preserved for
 * backward compatibility with {@code ClientHandler}). Enables pure unit testing
 * without
 * global static mocking.</li>
 * <li><b>DTO / Projection Pattern ({@link ExchangeLogDto}):</b> Replaced direct
 * Gson serialization
 * of raw {@link HttpRequest}/{@link HttpResponse} objects (which serialized
 * {@code HttpBody}'s
 * {@code byte[]} as huge numeric arrays and coupled logs to internal field
 * names) with
 * explicit metadata projections containing status, method, target, headers, and
 * byte counts.</li>
 * <li><b>Thread-Safety Fix:</b> Replaced {@code Utilities.formatTimestamp}
 * (which uses a shared,
 * non-thread-safe {@code SimpleDateFormat}) with an immutable, thread-safe
 * {@link DateTimeFormatter} in UTC.</li>
 * <li><b>Structured Logging Hygiene:</b> Defaulted Gson output to single-line
 * JSON (NDJSON-safe
 * under concurrent threads; optional pretty-printing remains configurable via
 * constructor) and
 * updated references to use corrected getters ({@code getIpAddress},
 * {@code getClientIpAddress},
 * {@code getResourceSize}).</li>
 * </ul>
 */
public class LoggerService {
    private static final Logger DEFAULT_LOGGER = LogManager.getLogger(LoggerService.class);
    private static final DateTimeFormatter UTC_TIMESTAMP_FORMATTER = DateTimeFormatter
            .ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneOffset.UTC);

    public static final LoggerService DEFAULT = new LoggerService(DEFAULT_LOGGER::info, false);

    private final LogSink logSink;
    private final Gson gson;

    /**
     * Strategy / Dependency Inversion sink for formatted structured log lines.
     */
    @FunctionalInterface
    public interface LogSink {
        void write(String jsonEntry);
    }

    public LoggerService() {
        this(DEFAULT_LOGGER::info, false);
    }

    public LoggerService(LogSink logSink) {
        this(logSink, false);
    }

    public LoggerService(LogSink logSink, boolean prettyPrint) {
        this.logSink = Objects.requireNonNull(logSink, "logSink");
        GsonBuilder builder = new GsonBuilder();
        if (prettyPrint) {
            builder.setPrettyPrinting();
        }
        this.gson = builder.create();
    }

    /**
     * Formats and writes an HTTP request/response exchange to the configured
     * {@link LogSink}.
     */
    public void log(HttpRequestLog requestLog, HttpResponseLog responseLog) {
        logSink.write(formatJson(requestLog, responseLog));
    }

    /**
     * Projects {@link HttpRequestLog} and {@link HttpResponseLog} into safe,
     * body-free metadata DTOs
     * and serializes the exchange to JSON.
     */
    public String formatJson(HttpRequestLog requestLog, HttpResponseLog responseLog) {
        Objects.requireNonNull(requestLog, "requestLog");
        Objects.requireNonNull(responseLog, "responseLog");
        ExchangeLogDto dto = ExchangeLogDto.from(requestLog, responseLog);
        return gson.toJson(dto);
    }

    /** Initializes the logging provider before worker threads can be interrupted at shutdown. */
    public static void initialize() {
        DEFAULT_LOGGER.isInfoEnabled();
    }

    /**
     * Backward-compatible static entry point retained for {@code ClientHandler};
     * delegates to {@link #DEFAULT}.
     */
    public static void logRequestAndResponse(HttpRequestLog requestLog, HttpResponseLog responseLog) {
        DEFAULT.log(requestLog, responseLog);
    }

    /**
     * Data Transfer Object (DTO) decoupling internal HTTP domain models (and binary
     * bodies)
     * from the external JSON log schema.
     */
    private record ExchangeLogDto(RequestLogDto request, ResponseLogDto response) {
        private static ExchangeLogDto from(HttpRequestLog requestLog, HttpResponseLog responseLog) {
            HttpRequest req = requestLog.getHttpRequest();
            HttpResponse resp = responseLog.getHttpResponse();

            var requestDto = new RequestLogDto(
                    requestLog.getRequestId(),
                    requestLog.getIpAddress(),
                    UTC_TIMESTAMP_FORMATTER.format(requestLog.timestampInstant()),
                    req.method().name(),
                    req.target(),
                    req.version(),
                    req.headers().asMap(),
                    requestLog.bodySize());

            var responseDto = new ResponseLogDto(
                    responseLog.getResponseId(),
                    responseLog.getRequestId(),
                    responseLog.getClientIpAddress(),
                    responseLog.getProcessingTime() + " ms",
                    resp.status().code(),
                    resp.status().reasonPhrase(),
                    resp.headers().asMap(),
                    responseLog.getResourceSize());

            return new ExchangeLogDto(requestDto, responseDto);
        }
    }

    private record RequestLogDto(
            String requestId,
            String ipAddress,
            String timestamp,
            String method,
            String target,
            String version,
            Map<String, List<String>> headers,
            int bodySize) {
    }

    private record ResponseLogDto(
            String responseId,
            String requestId,
            String clientIpAddress,
            String processingTime,
            int statusCode,
            String reasonPhrase,
            Map<String, List<String>> headers,
            int resourceSize) {
    }
}
