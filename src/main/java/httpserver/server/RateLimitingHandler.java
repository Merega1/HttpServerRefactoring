package httpserver.server;

import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;

import java.util.Objects;

public final class RateLimitingHandler implements RequestHandler {
    private final RequestHandler delegate;
    private final RateLimiter limiter;

    public RateLimitingHandler(RequestHandler delegate, RateLimiter limiter) {
        this.delegate = Objects.requireNonNull(delegate);
        this.limiter = Objects.requireNonNull(limiter);
    }

    @Override
    public HttpResponse handle(HttpRequest request, String clientIpAddress) {
        if (limiter.allowRequest(clientIpAddress)) {
            return delegate.handle(request, clientIpAddress);
        }
        return HttpResponse.builder(HttpStatus.TOO_MANY_REQUESTS)
                .header("Connection", "close")
                .text("Too Many Requests")
                .build();
    }
}
