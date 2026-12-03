package httpserver.server;

import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;
import httpserver.routing.Router;

import java.util.Objects;

public final class RoutingHandler implements RequestHandler {
    private final Router router;

    /** Creates a request handler backed by the supplied router. */
    public RoutingHandler(Router router) {
        this.router = Objects.requireNonNull(router);
    }

    /** Runs the matching route and returns a 404 response if no route matches. */
    @Override
    public HttpResponse handle(HttpRequest request, String clientIpAddress) {
        return router.match(request)
                .map(route -> route.handle(request))
                .orElseGet(() -> HttpResponse.builder(HttpStatus.NOT_FOUND).build());
    }
}
