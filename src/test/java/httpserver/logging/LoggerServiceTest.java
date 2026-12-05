package httpserver.logging;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoggerServiceTest {
    @Test
    void logsStructuredJsonMetadataWithoutDumpingBinaryBodies() {
        List<String> captured = new ArrayList<>();
        var loggerService = new LoggerService(captured::add);

        var request = HttpRequest.builder(HttpMethod.POST, "/create/bin.dat", "HTTP/1.1")
                .header("Host", "localhost")
                .body(new byte[]{0x01, 0x02, (byte) 0xFF})
                .build();
        // 2023-11-14T22:13:20.123Z -> 1700000000123 ms
        var requestLog = new HttpRequestLog("req-42", request, "192.168.1.10", 1_700_000_000_123L);

        var response = HttpResponse.builder(HttpStatus.CREATED)
                .header("ETag", "etag-bin")
                .body(new byte[]{0x1F, (byte) 0x8B, 0x08, 0x00})
                .build();
        var responseLog = new HttpResponseLog("resp-42", "req-42", "192.168.1.10", 17L, response);

        loggerService.log(requestLog, responseLog);

        assertEquals(1, captured.size());
        String jsonLine = captured.get(0);
        assertFalse(jsonLine.contains("\n"), "Default structured log should be single-line NDJSON");

        JsonObject root = JsonParser.parseString(jsonLine).getAsJsonObject();
        JsonObject reqJson = root.getAsJsonObject("request");
        assertEquals("req-42", reqJson.get("requestId").getAsString());
        assertEquals("192.168.1.10", reqJson.get("ipAddress").getAsString());
        assertEquals("2023-11-14 22:13:20.123", reqJson.get("timestamp").getAsString());
        assertEquals("POST", reqJson.get("method").getAsString());
        assertEquals("/create/bin.dat", reqJson.get("target").getAsString());
        assertEquals("HTTP/1.1", reqJson.get("version").getAsString());
        assertEquals(3, reqJson.get("bodySize").getAsInt());
        assertNull(reqJson.get("body"));

        JsonObject respJson = root.getAsJsonObject("response");
        assertEquals("resp-42", respJson.get("responseId").getAsString());
        assertEquals("req-42", respJson.get("requestId").getAsString());
        assertEquals("192.168.1.10", respJson.get("clientIpAddress").getAsString());
        assertEquals("17 ms", respJson.get("processingTime").getAsString());
        assertEquals(201, respJson.get("statusCode").getAsInt());
        assertEquals("Created", respJson.get("reasonPhrase").getAsString());
        assertEquals(4, respJson.get("resourceSize").getAsInt());
        assertNull(respJson.get("body"));
    }

    @Test
    void supportsOptionalPrettyPrintingAndStaticCompatibilityWrapper() {
        List<String> prettyLines = new ArrayList<>();
        var prettyLogger = new LoggerService(prettyLines::add, true);

        var request = HttpRequest.builder(HttpMethod.GET, "/ping", "HTTP/1.1").build();
        var requestLog = HttpRequestLog.of(request, "127.0.0.1", Instant.ofEpochMilli(0L));
        var response = HttpResponse.builder(HttpStatus.OK).text("Pong").build();
        var responseLog = HttpResponseLog.of(requestLog, Duration.ofMillis(2), response);

        prettyLogger.log(requestLog, responseLog);
        assertTrue(prettyLines.get(0).contains("\n"));

        // Smoke-check default constructor and static compatibility method used by ClientHandler.
        new LoggerService();
        LoggerService.logRequestAndResponse(requestLog, responseLog);
    }

    @Test
    void formatsUtcTimestampsSafelyUnderConcurrentAccess() throws Exception {
        List<String> captured = Collections.synchronizedList(new ArrayList<>());
        var loggerService = new LoggerService(captured::add);

        var request = HttpRequest.builder(HttpMethod.GET, "/file/a.txt", "HTTP/1.1").build();
        var response = HttpResponse.builder(HttpStatus.OK).text("ok").build();

        int threads = 12;
        var pool = Executors.newFixedThreadPool(threads);
        var startGate = new CountDownLatch(1);
        var doneGate = new CountDownLatch(threads);
        try {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                pool.submit(() -> {
                    try {
                        startGate.await();
                        var reqLog = new HttpRequestLog("req-" + idx, request, "127.0.0.1", 1_700_000_000_000L);
                        var respLog = new HttpResponseLog("resp-" + idx, "req-" + idx, "127.0.0.1", 5L, response);
                        loggerService.log(reqLog, respLog);
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    } finally {
                        doneGate.countDown();
                    }
                });
            }
            startGate.countDown();
            assertTrue(doneGate.await(5, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertEquals(threads, captured.size());
        for (String line : captured) {
            JsonObject root = JsonParser.parseString(line).getAsJsonObject();
            assertEquals("2023-11-14 22:13:20.000",
                    root.getAsJsonObject("request").get("timestamp").getAsString());
        }
    }

    @Test
    void rejectsNullSinkAndNullLogEntries() {
        var request = HttpRequest.builder(HttpMethod.GET, "/ping", "HTTP/1.1").build();
        var requestLog = new HttpRequestLog("req-1", request, "127.0.0.1", 0L);
        var response = HttpResponse.builder(HttpStatus.OK).text("Pong").build();
        var responseLog = new HttpResponseLog("resp-1", "req-1", "127.0.0.1", 0L, response);

        var loggerService = new LoggerService(entry -> {});

        assertThrows(NullPointerException.class, () -> new LoggerService(null));
        assertThrows(NullPointerException.class, () -> new LoggerService(null, true));
        assertThrows(NullPointerException.class, () -> loggerService.log(null, responseLog));
        assertThrows(NullPointerException.class, () -> loggerService.log(requestLog, null));
        assertThrows(NullPointerException.class, () -> loggerService.formatJson(null, responseLog));
        assertThrows(NullPointerException.class, () -> loggerService.formatJson(requestLog, null));
    }
}
