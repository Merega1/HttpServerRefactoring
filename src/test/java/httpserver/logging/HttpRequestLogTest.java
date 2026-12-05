package httpserver.logging;

import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpRequestLogTest {
    @Test
    void constructsValidEntryWithGeneratedUuidAndLegacyAlias() {
        var request = HttpRequest.builder(HttpMethod.GET, "/file/demo.txt", "HTTP/1.1").build();
        var log = new HttpRequestLog(request, " 127.0.0.1 ", 1_700_000_000_000L);

        assertNotNull(UUID.fromString(log.getRequestId()));
        assertEquals("127.0.0.1", log.getIpAddress());
        assertEquals("127.0.0.1", log.getIpAddresse());
        assertEquals(1_700_000_000_000L, log.getTimestamp());
        assertEquals(Instant.ofEpochMilli(1_700_000_000_000L), log.timestampInstant());
        assertEquals(request, log.getHttpRequest());
        assertEquals(HttpMethod.GET, log.method());
        assertEquals("/file/demo.txt", log.target());
        assertEquals(0, log.bodySize());
    }

    @Test
    void supportsStaticFactoryMethodsAndValueEquality() {
        var request = HttpRequest.builder(HttpMethod.UPDATE, "/update/demo.txt", "HTTP/1.1")
                .text("hello")
                .build();
        Instant now = Instant.ofEpochMilli(1_700_000_001_234L);

        var first = new HttpRequestLog("req-1", request, "10.0.0.2", 1_700_000_001_234L);
        var equalCopy = new HttpRequestLog("req-1", request, "10.0.0.2", 1_700_000_001_234L);
        var differentId = new HttpRequestLog("req-2", request, "10.0.0.2", 1_700_000_001_234L);

        assertEquals(first, equalCopy);
        assertEquals(first.hashCode(), equalCopy.hashCode());
        assertNotEquals(first, differentId);
        assertEquals(5, first.bodySize());
        assertTrue(first.toString().contains("req-1"));
        assertTrue(first.toString().contains("/update/demo.txt"));

        var fromInstant = HttpRequestLog.of(request, "10.0.0.3", now);
        assertEquals(now, fromInstant.timestampInstant());

        var captured = HttpRequestLog.capture(request, "10.0.0.4");
        assertTrue(captured.getTimestamp() > 0);
    }

    @Test
    void rejectsNullBlankOrNegativeArguments() {
        var request = HttpRequest.builder(HttpMethod.GET, "/ping", "HTTP/1.1").build();

        assertThrows(NullPointerException.class, () -> new HttpRequestLog(null, "127.0.0.1", 0));
        assertThrows(NullPointerException.class, () -> new HttpRequestLog(request, null, 0));
        assertThrows(IllegalArgumentException.class, () -> new HttpRequestLog(request, "   ", 0));
        assertThrows(IllegalArgumentException.class, () -> new HttpRequestLog(request, "127.0.0.1", -1));
        assertThrows(NullPointerException.class, () -> new HttpRequestLog(null, request, "127.0.0.1", 0));
        assertThrows(IllegalArgumentException.class, () -> new HttpRequestLog("  ", request, "127.0.0.1", 0));
        assertThrows(NullPointerException.class, () -> HttpRequestLog.of(request, "127.0.0.1", null));
    }
}
