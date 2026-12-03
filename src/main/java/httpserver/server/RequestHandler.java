package httpserver.server;

import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;

@FunctionalInterface
public interface RequestHandler {
    /** Produces an HTTP response for the parsed request and the originating IP address. */
    HttpResponse handle(HttpRequest request, String clientIpAddress);
}
