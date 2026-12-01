package httpserver.routing;

import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Pattern;

public class Router {
    private static final Pattern FINAL_PARAMETER = Pattern.compile("(/[^{}]*)\\{([A-Za-z][A-Za-z0-9_]*)\\}");

    private final Map<RouteKey, Function<HttpRequest, HttpResponse>> routes = new ConcurrentHashMap<>();
    private final Map<RouteKey, ParameterizedRoute> parameterizedRoutes = new ConcurrentHashMap<>();

    public void addRoute(String method, String path, Function<HttpRequest, HttpResponse> handler) {
        routes.put(new RouteKey(method, path), handler);
    }

    public Function<HttpRequest, HttpResponse> getHandler(String method, String target) {
        return routes.get(new RouteKey(method, target));
    }

    public void addRoute(HttpMethod method, String template,
                         BiFunction<HttpRequest, Map<String, String>, HttpResponse> handler) {
        var match = FINAL_PARAMETER.matcher(template);
        if (!match.matches() || !match.group(1).endsWith("/")) {
            throw new IllegalArgumentException("Expected a route ending in /{parameter}");
        }
        var route = new ParameterizedRoute(match.group(2), Objects.requireNonNull(handler));
        parameterizedRoutes.put(new RouteKey(method.name(), match.group(1)), route);
    }

    public Optional<RouteMatch> match(HttpRequest request) {
        String method = request.method().name();
        String path = request.target().split("\\?", 2)[0];
        Function<HttpRequest, HttpResponse> exact = getHandler(method, path);
        if (exact != null) {
            return Optional.of(new RouteMatch((message, parameters) -> exact.apply(message), Map.of()));
        }

        int separator = path.lastIndexOf('/');
        if (separator == path.length() - 1) {
            return Optional.empty();
        }
        ParameterizedRoute route = parameterizedRoutes.get(new RouteKey(method, path.substring(0, separator + 1)));
        if (route == null) {
            return Optional.empty();
        }
        return Optional.of(new RouteMatch(route.handler(), Map.of(route.name(), path.substring(separator + 1))));
    }

    public record RouteMatch(BiFunction<HttpRequest, Map<String, String>, HttpResponse> handler,
                             Map<String, String> pathParameters) {
        public RouteMatch {
            Objects.requireNonNull(handler, "handler");
            pathParameters = Map.copyOf(pathParameters);
        }

        public HttpResponse handle(HttpRequest request) {
            return handler.apply(request, pathParameters);
        }
    }

    private record ParameterizedRoute(String name, BiFunction<HttpRequest, Map<String, String>, HttpResponse> handler) {}

    private record RouteKey(String method, String path) {
        private RouteKey {
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(path, "path");
        }
    }
}
