package httpserver.logging;

import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpResponseLogTest {
    @Test
    void constructsValidEntryWithGeneratedUuidAndLegacyAliases() {
        var response = HttpResponse.builder(HttpStatus.OK).text("hello").build();
        var log = new HttpResponseLog("req-123", " 127.0.0.1 ", 42L, response);

        assertNotNull(UUID.fromString(log.getResponseId()));
        assertEquals("req-123", log.getRequestId());
        assertEquals("127.0.0.1", log.getClientIpAddress());
        assertEquals("127.0.0.1", log.getClientIpAddresse());
        assertEquals(42L, log.getProcessingTime());
        assertEquals(Duration.ofMillis(42), log.processingTimeDuration());
        assertEquals(5, log.getResourceSize());
        assertEquals(5, log.getResoureceSize());
        assertEquals(200, log.statusCode());
        assertEquals("OK", log.reasonPhrase());
        assertEquals(response, log.getHttpResponse());
    }

    @Test
    void supportsFactoriesBodylessResponsesAndValueEquality() {
        var request = HttpRequest.builder(HttpMethod.GET, "/file/demo.txt", "HTTP/1.1").build();
        var requestLog = new HttpRequestLog("req-99", request, "10.0.0.5", 1_700_000_000_000L);
        var notModified = HttpResponse.builder(HttpStatus.NOT_MODIFIED).header("ETag", "tag1").build();

        var fromRequestLog = HttpResponseLog.of(requestLog, Duration.ofMillis(15), notModified);
        assertEquals("req-99", fromRequestLog.getRequestId());
        assertEquals("10.0.0.5", fromRequestLog.getClientIpAddress());
        assertEquals(15L, fromRequestLog.getProcessingTime());
        assertEquals(0, fromRequestLog.getResourceSize());
        assertEquals(304, fromRequestLog.statusCode());

        var first = new HttpResponseLog("resp-1", "req-99", "10.0.0.5", 15L, notModified);
        var copy = new HttpResponseLog("resp-1", "req-99", "10.0.0.5", 15L, notModified);
        var other = new HttpResponseLog("resp-2", "req-99", "10.0.0.5", 15L, notModified);

        assertEquals(first, copy);
        assertEquals(first.hashCode(), copy.hashCode());
        assertNotEquals(first, other);
        assertTrue(first.toString().contains("resp-1"));
        assertTrue(first.toString().contains("304"));
    }

    @Test
    void rejectsNullBlankAndNegativeArguments() {
        var response = HttpResponse.builder(HttpStatus.OK).text("ok").build();

        assertThrows(NullPointerException.class, () -> new HttpResponseLog(null, "127.0.0.1", 0, response));
        assertThrows(IllegalArgumentException.class, () -> new HttpResponseLog("  ", "127.0.0.1", 0, response));
        assertThrows(NullPointerException.class, () -> new HttpResponseLog("req-1", null, 0, response));
        assertThrows(IllegalArgumentException.class, () -> new HttpResponseLog("req-1", "   ", 0, response));
        assertThrows(IllegalArgumentException.class, () -> new HttpResponseLog("req-1", "127.0.0.1", -1, response));
        assertThrows(NullPointerException.class, () -> new HttpResponseLog("req-1", "127.0.0.1", 0, null));
        assertThrows(NullPointerException.class,
                () -> new HttpResponseLog(null, "req-1", "127.0.0.1", 0, response));
        assertThrows(IllegalArgumentException.class,
                () -> new HttpResponseLog("  ", "req-1", "127.0.0.1", 0, response));
        assertThrows(NullPointerException.class,
                () -> HttpResponseLog.of((HttpRequestLog) null, Duration.ZERO, response));
        assertThrows(NullPointerException.class,
                () -> HttpResponseLog.of("req-1", "127.0.0.1", null, response));
        assertThrows(IllegalArgumentException.class,
                () -> HttpResponseLog.of("req-1", "127.0.0.1", Duration.ofMillis(-5), response));
    }
}
