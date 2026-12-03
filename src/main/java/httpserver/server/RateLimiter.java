package httpserver.server;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

public final class RateLimiter {
    private final int maxRequests;
    private final long windowNanos;
    private final LongSupplier nanoTime;
    // Insertion order tracks the time of each IP's most recent admitted request.
    private final Map<String, Deque<Long>> requestsByIp = new LinkedHashMap<>();

    public RateLimiter(int maxRequests, Duration window) {
        this(maxRequests, window, System::nanoTime);
    }

    RateLimiter(int maxRequests, Duration window, LongSupplier nanoTime) {
        this.windowNanos = window.toNanos();
        if (maxRequests <= 0 || windowNanos <= 0) {
            throw new IllegalArgumentException("Maximum requests and window must be positive");
        }
        this.maxRequests = maxRequests;
        this.nanoTime = Objects.requireNonNull(nanoTime);
    }

    public synchronized boolean allowRequest(String clientIpAddress) {
        Objects.requireNonNull(clientIpAddress);
        long now = nanoTime.getAsLong();
        evictIdleClients(now);
        Deque<Long> requests = requestsByIp.get(clientIpAddress);
        if (requests == null) {
            requests = new ArrayDeque<>();
        }
        while (!requests.isEmpty() && hasExpired(requests.getFirst(), now)) {
            requests.removeFirst();
        }
        if (requests.size() >= maxRequests) {
            return false;
        }

        requests.addLast(now);
        requestsByIp.remove(clientIpAddress);
        requestsByIp.put(clientIpAddress, requests);
        return true;
    }

    private void evictIdleClients(long now) {
        var clients = requestsByIp.values().iterator();
        while (clients.hasNext() && hasExpired(clients.next().getLast(), now)) {
            clients.remove();
        }
    }

    private boolean hasExpired(long timestamp, long now) {
        return now - timestamp >= windowNanos;
    }
}
