package httpserver.routing;

import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouterTest {
    @Test
    void eachRouterOwnsItsRoutes() {
        Router first = new Router();
        Function<HttpRequest, HttpResponse> firstHandler = request -> HttpResponse.builder(HttpStatus.OK).build();
        first.addRoute("GET", "/file", firstHandler);

        Router second = new Router();
        Function<HttpRequest, HttpResponse> secondHandler = request -> HttpResponse.builder(HttpStatus.CREATED).build();
        second.addRoute("GET", "/file", secondHandler);

        assertSame(firstHandler, first.getHandler("GET", "/file"));
        assertSame(secondHandler, second.getHandler("GET", "/file"));
    }

    @Test
    void templateRoutesAreInstanceLocal() {
        Router router = new Router();
        RouteHandler handler = (request, params) -> HttpResponse.builder(HttpStatus.OK).build();
        router.addRoute(HttpMethod.GET, "/file/{filename}", handler);
        var request = HttpRequest.builder(HttpMethod.GET, "/file/demo.txt", "HTTP/1.1").build();

        assertSame(handler, router.match(request).orElseThrow().handler());
        assertTrue(new Router().match(request).isEmpty());
    }

    @Test
    void routeMatchesBothMethodAndPath() {
        Router router = new Router();
        Function<HttpRequest, HttpResponse> readFile = request -> HttpResponse.builder(HttpStatus.OK).build();
        Function<HttpRequest, HttpResponse> createFile = request -> HttpResponse.builder(HttpStatus.CREATED).build();
        Function<HttpRequest, HttpResponse> readStatus = request -> HttpResponse.builder(HttpStatus.NOT_MODIFIED).build();
        router.addRoute("GET", "/file", readFile);
        router.addRoute("POST", "/file", createFile);
        router.addRoute("GET", "/status", readStatus);

        assertSame(readFile, router.getHandler("GET", "/file"));
        assertSame(createFile, router.getHandler("POST", "/file"));
        assertSame(readStatus, router.getHandler("GET", "/status"));

        var get = HttpRequest.builder(HttpMethod.GET, "/file", "HTTP/1.1").build();
        var post = HttpRequest.builder(HttpMethod.POST, "/file", "HTTP/1.1").build();
        var status = HttpRequest.builder(HttpMethod.GET, "/status", "HTTP/1.1").build();
        assertEquals(HttpStatus.OK, router.match(get).orElseThrow().handle(get).status());
        assertEquals(HttpStatus.CREATED, router.match(post).orElseThrow().handle(post).status());
        assertEquals(HttpStatus.NOT_MODIFIED, router.match(status).orElseThrow().handle(status).status());
    }

    @Test
    void missingRouteReturnsNull() {
        Router router = new Router();
        router.addRoute("GET", "/file", request -> HttpResponse.builder(HttpStatus.OK).build());

        assertNull(router.getHandler("GET", "/missing"));
        assertNull(router.getHandler("POST", "/file"));
        assertNull(router.getHandler("INVALID", "/file"));

        var missingPath = HttpRequest.builder(HttpMethod.GET, "/missing", "HTTP/1.1").build();
        var wrongMethod = HttpRequest.builder(HttpMethod.POST, "/file", "HTTP/1.1").build();
        assertTrue(router.match(missingPath).isEmpty());
        assertTrue(router.match(wrongMethod).isEmpty());
    }

    @Test
    void legacyLookupConsidersOnlyExactRoutes() {
        Router router = new Router();
        router.addRoute(HttpMethod.GET, "/file/{filename}",
                (request, params) -> HttpResponse.builder(HttpStatus.OK).build());

        assertNull(router.getHandler("GET", "/file/{filename}"));
        assertNull(router.getHandler("GET", "/file/demo.txt"));
    }

    @Test
    void exactRoutesTakePriorityAndReuseTheirAdapter() {
        Router router = new Router();
        router.addRoute(HttpMethod.GET, "/file/{filename}",
                (request, params) -> HttpResponse.builder(HttpStatus.OK).build());

        var request = HttpRequest.builder(HttpMethod.GET, "/file/index.txt?download=1", "HTTP/1.1").build();
        Function<HttpRequest, HttpResponse> exact = received -> {
            assertSame(request, received);
            return HttpResponse.builder(HttpStatus.CREATED).build();
        };
        router.addExactRoute(HttpMethod.GET, "/file/index.txt", exact);

        var match = router.match(request).orElseThrow();

        assertTrue(match.pathParameters().isEmpty());
        assertEquals(HttpStatus.CREATED, match.handle(request).status());
        assertSame(match.handler(), router.match(request).orElseThrow().handler());
        assertSame(exact, router.getHandler("GET", "/file/index.txt"));
    }

    @Test
    void secondRegistrationReplacesTheSameRoute() {
        Router router = new Router();
        router.addExactRoute(HttpMethod.GET, "/file", request -> HttpResponse.builder(HttpStatus.OK).build());
        Function<HttpRequest, HttpResponse> replacement =
                request -> HttpResponse.builder(HttpStatus.CREATED).build();
        router.addRoute("GET", "/file", replacement);

        var request = HttpRequest.builder(HttpMethod.GET, "/file", "HTTP/1.1").build();
        assertSame(replacement, router.getHandler("GET", "/file"));
        assertEquals(HttpStatus.CREATED, router.match(request).orElseThrow().handle(request).status());
    }

    @Test
    void secondTemplateRegistrationReplacesTheHandlerAndCaptureNameForItsMethod() {
        Router router = new Router();
        RouteHandler read = (request, params) -> HttpResponse.builder(HttpStatus.OK).build();
        RouteHandler create = (request, params) -> HttpResponse.builder(HttpStatus.CREATED).build();
        RouteHandler replacement = (request, params) -> HttpResponse.builder(HttpStatus.NOT_MODIFIED).build();
        router.addRoute(HttpMethod.GET, "/file/{filename}", read);
        router.addRoute(HttpMethod.POST, "/file/{filename}", create);
        router.addRoute(HttpMethod.GET, "/file/{name}", replacement);

        var get = HttpRequest.builder(HttpMethod.GET, "/file/demo.txt", "HTTP/1.1").build();
        var post = HttpRequest.builder(HttpMethod.POST, "/file/demo.txt", "HTTP/1.1").build();
        var getMatch = router.match(get).orElseThrow();
        var postMatch = router.match(post).orElseThrow();

        assertSame(replacement, getMatch.handler());
        assertEquals(Map.of("name", "demo.txt"), getMatch.pathParameters());
        assertSame(create, postMatch.handler());
        assertEquals(Map.of("filename", "demo.txt"), postMatch.pathParameters());
    }

    @ParameterizedTest
    @EnumSource(HttpMethod.class)
    void legacyRegistrationAcceptsEachSupportedMethodName(HttpMethod method) {
        Router router = new Router();
        var response = HttpResponse.builder(HttpStatus.OK).build();
        Function<HttpRequest, HttpResponse> handler = request -> response;
        router.addRoute(method.name(), "/file", handler);
        var request = HttpRequest.builder(method, "/file", "HTTP/1.1").build();

        assertSame(handler, router.getHandler(method.name(), "/file"));
        assertSame(response, router.match(request).orElseThrow().handle(request));
    }

    @Test
    void rejectsUnsupportedMethodAtLegacyRegistration() {
        Router router = new Router();
        assertThrows(IllegalArgumentException.class,
                () -> router.addRoute("INVALID", "/file", request -> HttpResponse.builder(HttpStatus.OK).build()));
    }

    @ParameterizedTest
    @EmptySource
    @ValueSource(strings = {"file/demo.txt", "/file?view=full", "/file#details", "/two words", "/file\tname", "/file\\name"})
    void exactRegistrationRejectsInvalidPaths(String path) {
        Router router = new Router();
        Function<HttpRequest, HttpResponse> handler = request -> HttpResponse.builder(HttpStatus.OK).build();

        assertThrows(IllegalArgumentException.class, () -> router.addExactRoute(HttpMethod.GET, path, handler));
        assertThrows(IllegalArgumentException.class, () -> router.addRoute("GET", path, handler));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "file/{name}", "/file?view=/{name}", "/file#details/{name}", "/two words/{name}",
            "/file\tname/{name}", "/file\\name/{name}", "/file/{9name}", "/file/{name}/more", "/file/prefix{name}"
    })
    void templateRegistrationRejectsInvalidPaths(String template) {
        Router router = new Router();

        assertThrows(IllegalArgumentException.class, () -> router.addRoute(HttpMethod.GET, template,
                (request, parameters) -> HttpResponse.builder(HttpStatus.OK).build()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/files/a%2Fb%20c.txt"})
    void exactRoutesMatchRootAndPercentEncodedPathsWithQueries(String path) {
        Router router = new Router();
        var response = HttpResponse.builder(HttpStatus.OK).build();
        router.addExactRoute(HttpMethod.GET, path, request -> response);
        var request = HttpRequest.builder(HttpMethod.GET, path + "?download=1", "HTTP/1.1").build();

        assertSame(response, router.match(request).orElseThrow().handle(request));
    }

    @Test
    void templateMatchesAnEncodedPrefixAndPreservesTheEncodedSegment() {
        Router router = new Router();
        router.addRoute(HttpMethod.GET, "/files%20and%20folders/{name}",
                (request, parameters) -> HttpResponse.builder(HttpStatus.OK).build());
        var request = HttpRequest.builder(HttpMethod.GET,
                "/files%20and%20folders/a%2Fb%3F.txt?download=1", "HTTP/1.1").build();

        assertEquals(Map.of("name", "a%2Fb%3F.txt"), router.match(request).orElseThrow().pathParameters());
    }

    @Test
    void matchingReturnsTheRegisteredStrategyWithItsPathParameters() {
        Router router = new Router();
        RouteHandler strategy = (request, params) ->
                HttpResponse.builder(HttpStatus.OK).text(params.get("filename")).build();
        router.addRoute(HttpMethod.GET, "/file/{filename}", strategy);

        var request = HttpRequest.builder(HttpMethod.GET, "/file/demo.txt", "HTTP/1.1").build();
        var match = router.match(request).orElseThrow();

        assertSame(strategy, match.handler());
        assertEquals(Map.of("filename", "demo.txt"), match.pathParameters());
    }

    @Test
    void matchesFilenameSeparatelyFromTheFullTarget() {
        Router router = new Router();
        var request = HttpRequest.builder(HttpMethod.GET, "/file/demo.txt?next=/other?download=1", "HTTP/1.1").build();
        router.addRoute(HttpMethod.GET, "/file/{filename}", (received, params) -> {
            assertSame(request, received);
            return HttpResponse.builder(HttpStatus.OK).header("X-Test-File", params.get("filename")).build();
        });

        var match = router.match(request).orElseThrow();
        assertEquals(Map.of("filename", "demo.txt"), match.pathParameters());
        assertEquals("demo.txt", match.handle(request).headers().firstValue("X-Test-File").orElseThrow());
    }

    @ParameterizedTest
    @CsvSource({
            "GET, /files/demo.txt",
            "GET, /file",
            "GET, /file/",
            "GET, /file/?next=demo.txt",
            "GET, /file/folder/demo.txt",
            "GET, /file/demo.txt/",
            "POST, /file/demo.txt"
    })
    void templateRequiresItsMethodAndOneNonemptyFinalSegment(HttpMethod method, String target) {
        Router router = new Router();
        router.addRoute(HttpMethod.GET, "/file/{filename}",
                (request, params) -> HttpResponse.builder(HttpStatus.OK).build());
        var request = HttpRequest.builder(method, target, "HTTP/1.1").build();

        assertTrue(router.match(request).isEmpty());
    }
}
