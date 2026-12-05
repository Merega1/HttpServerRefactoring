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

    private final Map<RouteKey, ExactRouteAdapter> exactRoutes = new ConcurrentHashMap<>();
    private final Map<RouteKey, ParameterizedRoute> parameterizedRoutes = new ConcurrentHashMap<>();

    /** Registers an exact route using the name of a supported HTTP method. */
    public void addRoute(String method, String path, Function<HttpRequest, HttpResponse> handler) {
        addExactRoute(HttpMethod.valueOf(method), path, handler);
    }

    /** Registers an exact route, replacing an earlier handler for the same method and path. */
    public void addExactRoute(HttpMethod method, String path, Function<HttpRequest, HttpResponse> handler) {
        requireRoutePath(path);
        exactRoutes.put(new RouteKey(method, path), new ExactRouteAdapter(Objects.requireNonNull(handler)));
    }

    /** Looks up a literal path and returns its original exact-route function, or null. */
    public Function<HttpRequest, HttpResponse> getHandler(String method, String target) {
        Objects.requireNonNull(target, "target");
        HttpMethod parsedMethod;
        try {
            parsedMethod = HttpMethod.valueOf(method);
        } catch (IllegalArgumentException e) {
            return null;
        }
        ExactRouteAdapter route = exactRoutes.get(new RouteKey(parsedMethod, target));
        return route == null ? null : route.delegate();
    }

    /** Registers a route with one named parameter in its final path segment. */
    public void addRoute(HttpMethod method, String template,
                         BiFunction<HttpRequest, Map<String, String>, HttpResponse> handler) {
        var match = FINAL_PARAMETER.matcher(template);
        if (!match.matches() || !match.group(1).endsWith("/")) {
            throw new IllegalArgumentException("Expected a route ending in /{parameter}");
        }
        String prefix = match.group(1);
        requireRoutePath(prefix);
        var route = new ParameterizedRoute(match.group(2), asRouteHandler(handler));
        parameterizedRoutes.put(new RouteKey(method, prefix), route);
    }

    /** Requires a path that can occur in a request, with any query excluded. */
    private static void requireRoutePath(String path) {
        Objects.requireNonNull(path, "path");
        if (!HttpRequest.isOriginTarget(path) || path.indexOf('?') >= 0) {
            throw new IllegalArgumentException("Expected a valid HTTP path without a query");
        }
    }

    /** Selects a route by method and path, ignoring the query and checking exact routes first. */
    public Optional<RouteMatch> match(HttpRequest request) {
        HttpMethod method = request.method();
        String target = request.target();
        int query = target.indexOf('?');
        String path = query < 0 ? target : target.substring(0, query);
        ExactRouteAdapter exact = exactRoutes.get(new RouteKey(method, path));
        if (exact != null) {
            return Optional.of(new RouteMatch(exact, Map.of()));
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

    /** Holds the selected handler and the parameters captured for one request. */
    public record RouteMatch(RouteHandler handler, Map<String, String> pathParameters) {
        /** Requires a handler and copies the captured parameters into an immutable map. */
        public RouteMatch {
            Objects.requireNonNull(handler, "handler");
            pathParameters = Map.copyOf(pathParameters);
        }

        /** Accepts a generic two-argument function through the route-handler adapter. */
        public RouteMatch(BiFunction<HttpRequest, Map<String, String>, HttpResponse> handler,
                          Map<String, String> pathParameters) {
            this(asRouteHandler(handler), pathParameters);
        }

        /** Runs the selected handler with the supplied request and the captured parameters. */
        public HttpResponse handle(HttpRequest request) {
            return handler.handle(request, pathParameters);
        }
    }

    /** Reuses a route handler or adapts a generic two-argument function. */
    private static RouteHandler asRouteHandler(BiFunction<HttpRequest, Map<String, String>, HttpResponse> handler) {
        Objects.requireNonNull(handler, "handler");
        return handler instanceof RouteHandler routeHandler ? routeHandler : handler::apply;
    }

    private record ExactRouteAdapter(Function<HttpRequest, HttpResponse> delegate) implements RouteHandler {
        /** Passes the request to the original exact-route function. */
        @Override
        public HttpResponse handle(HttpRequest request, Map<String, String> pathParameters) {
            return delegate.apply(request);
        }
    }

    private record ParameterizedRoute(String name, RouteHandler handler) {}

    private record RouteKey(HttpMethod method, String path) {
        /** Requires both the method and the path used for lookup. */
        private RouteKey {
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(path, "path");
        }
    }
}
