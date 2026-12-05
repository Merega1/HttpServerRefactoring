package httpserver.routing;

import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;

import java.util.Map;
import java.util.function.BiFunction;

/** Strategy that produces a response for a matched route. */
@FunctionalInterface
public interface RouteHandler extends BiFunction<HttpRequest, Map<String, String>, HttpResponse> {
    /** Handles a request with its captured parameters, which are empty for an exact route. */
    HttpResponse handle(HttpRequest request, Map<String, String> pathParameters);

    /** Supports callers using the BiFunction interface by forwarding to handle. */
    @Override
    default HttpResponse apply(HttpRequest request, Map<String, String> pathParameters) {
        return handle(request, pathParameters);
    }
}
