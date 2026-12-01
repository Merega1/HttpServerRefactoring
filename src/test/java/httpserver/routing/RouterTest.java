package httpserver.routing;

import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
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
    }

    @Test
    void missingRouteReturnsNull() {
        Router router = new Router();
        router.addRoute("GET", "/file", request -> HttpResponse.builder(HttpStatus.OK).build());

        assertNull(router.getHandler("GET", "/missing"));
        assertNull(router.getHandler("POST", "/file"));
    }

    @Test
    void matchesFilenameSeparatelyFromTheFullTarget() {
        Router router = new Router();
        router.addRoute(HttpMethod.GET, "/file/{filename}", (request, params) ->
                HttpResponse.builder(HttpStatus.OK).header("X-Test-File", params.get("filename")).build());
        var request = HttpRequest.builder(HttpMethod.GET, "/file/demo.txt?download=1", "HTTP/1.1").build();

        var match = router.match(request).orElseThrow();
        assertEquals(Map.of("filename", "demo.txt"), match.pathParameters());
        assertEquals("/file/demo.txt?download=1", request.target());
        assertEquals("demo.txt", match.handle(request).headers().firstValue("X-Test-File").orElseThrow());
        assertTrue(router.match(HttpRequest.builder(HttpMethod.GET, "/file/", "HTTP/1.1").build()).isEmpty());
    }
}
