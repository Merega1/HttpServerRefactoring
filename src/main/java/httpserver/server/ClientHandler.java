package httpserver.server;

import httpserver.http.HeadersDetector;
import httpserver.http.HttpParseException;
import httpserver.http.HttpRequest;
import httpserver.http.HttpRequestParser;
import httpserver.http.HttpResponse;
import httpserver.http.HttpResponseWriter;
import httpserver.http.HttpStatus;
import httpserver.logging.HttpRequestLog;
import httpserver.logging.HttpResponseLog;
import httpserver.logging.LoggerService;
import httpserver.routing.Router;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.Optional;

public class ClientHandler implements Runnable {
    private final Socket clientSocket;
    private final Router router;
    private final String clientIpAddress;

    ClientHandler(Socket clientSocket, Router router, String clientIpAddress) {
        this.clientSocket = clientSocket;
        this.router = router;
        this.clientIpAddress = clientIpAddress;
    }

    @Override
    public void run() {
        var parser = new HttpRequestParser();
        var writer = new HttpResponseWriter();
        var detector = new HeadersDetector();
        RateLimiter rateLimiter = HttpServer.IP_RATE_LIMITER_MAP.get(clientIpAddress);

        try (Socket socket = clientSocket) {
            socket.setSoTimeout(60_000);
            var input = new BufferedInputStream(socket.getInputStream());
            var output = new BufferedOutputStream(socket.getOutputStream());

            boolean keepAlive = true;
            while (keepAlive) {
                Optional<HttpRequest> parsed;
                try {
                    parsed = parser.parse(input);
                } catch (HttpParseException e) {
                    writer.write(HttpResponse.builder(e.status()).build(), output, true);
                    break;
                }
                if (parsed.isEmpty()) {
                    break;
                }

                HttpRequest request = parsed.orElseThrow();
                long requestArrivalTime = System.currentTimeMillis();
                var requestLog = new HttpRequestLog(request, clientIpAddress, requestArrivalTime);
                HttpResponse response;
                if (rateLimiter.allowRequest(requestArrivalTime)) {
                    response = router.match(request)
                            .map(route -> route.handle(request))
                            .orElseGet(() -> HttpResponse.builder(HttpStatus.NOT_FOUND).build());
                    keepAlive = detector.isPersistantConnection(request.headers())
                            && response.headers().values("Connection").stream().noneMatch("close"::equalsIgnoreCase);
                } else {
                    response = HttpResponse.builder(HttpStatus.TOO_MANY_REQUESTS).text("Too Many Requests").build();
                    keepAlive = false;
                }

                writer.write(response, output, !keepAlive);
                long processingTime = System.currentTimeMillis() - requestArrivalTime;
                var responseLog = new HttpResponseLog(requestLog.getRequestId(), clientIpAddress, processingTime,
                        response);
                LoggerService.logRequestAndResponse(requestLog, responseLog);
            }
        } catch (IOException e) {
            System.out.println("Error: " + e.getMessage());
        }
    }
}
