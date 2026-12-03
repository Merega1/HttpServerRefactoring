package httpserver.server;

import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;

@FunctionalInterface
public interface RequestHandler {
    HttpResponse handle(HttpRequest request, String clientIpAddress);
}
