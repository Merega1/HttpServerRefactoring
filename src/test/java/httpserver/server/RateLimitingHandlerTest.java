package httpserver.server;

import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class RateLimitingHandlerTest {
    @Test
    void returns429WithoutCallingTheDelegateAgain() {
        var request = HttpRequest.builder(HttpMethod.GET, "/test", "HTTP/1.1").build();
        var allowed = HttpResponse.builder(HttpStatus.OK).build();
        var calls = new AtomicInteger();
        RequestHandler delegate = (message, ip) -> {
            assertSame(request, message);
            assertEquals("192.0.2.1", ip);
            calls.incrementAndGet();
            return allowed;
        };
        var handler = new RateLimitingHandler(delegate, new RateLimiter(1, Duration.ofMinutes(1), () -> 0));

        assertSame(allowed, handler.handle(request, "192.0.2.1"));
        var denied = handler.handle(request, "192.0.2.1");

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, denied.status());
        assertEquals("close", denied.headers().firstValue("Connection").orElseThrow());
        assertEquals(1, calls.get());
    }
}
