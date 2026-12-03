package httpserver.server;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimiterTest {
    @Test
    void expirationUsesASlidingWindowForEachClient() {
        var clock = new AtomicLong();
        var limiter = new RateLimiter(2, Duration.ofNanos(10), clock::get);

        assertTrue(limiter.allowRequest("192.0.2.1"));
        clock.set(3);
        assertTrue(limiter.allowRequest("192.0.2.1"));
        assertFalse(limiter.allowRequest("192.0.2.1"));
        assertTrue(limiter.allowRequest("192.0.2.2"));

        clock.set(9);
        assertFalse(limiter.allowRequest("192.0.2.1"));
        clock.set(10);
        assertTrue(limiter.allowRequest("192.0.2.1"));
        assertFalse(limiter.allowRequest("192.0.2.1"));
    }

    @Test
    void concurrentRequestsCannotSpendTheSameSlotTwice() throws Exception {
        var limiter = new RateLimiter(3, Duration.ofSeconds(1), () -> 0);
        var workers = Executors.newFixedThreadPool(4);
        try {
            List<Future<Boolean>> decisions = new ArrayList<>();
            for (int request = 0; request < 20; request++) {
                decisions.add(workers.submit(() -> limiter.allowRequest("192.0.2.1")));
            }
            int allowed = 0;
            for (Future<Boolean> decision : decisions) {
                if (decision.get(5, TimeUnit.SECONDS)) {
                    allowed++;
                }
            }
            assertEquals(3, allowed);
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void eachLimiterOwnsItsAllowance() {
        var first = new RateLimiter(1, Duration.ofSeconds(1), () -> 0);
        var second = new RateLimiter(1, Duration.ofSeconds(1), () -> 0);

        assertTrue(first.allowRequest("192.0.2.1"));
        assertFalse(first.allowRequest("192.0.2.1"));
        assertTrue(second.allowRequest("192.0.2.1"));
    }
}
