package httpserver.server;

import httpserver.http.HttpHeaders;
import httpserver.http.HttpParseException;
import httpserver.http.HttpRequest;
import httpserver.http.HttpRequestParser;
import httpserver.http.HttpResponse;
import httpserver.http.HttpResponseWriter;
import httpserver.logging.HttpRequestLog;
import httpserver.logging.HttpResponseLog;
import httpserver.logging.LoggerService;
import httpserver.routing.Router;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.Arrays;
import java.util.Optional;

public class ClientHandler implements Runnable {
    private final Socket clientSocket;
    private final RequestHandler handler;
    private final String clientIpAddress;

    ClientHandler(Socket clientSocket, RequestHandler handler, String clientIpAddress) {
        this.clientSocket = clientSocket;
        this.handler = handler;
        this.clientIpAddress = clientIpAddress;
    }

    /** Keeps direct router-based callers working through the shared request-handler API. */
    ClientHandler(Socket clientSocket, Router router, String clientIpAddress) {
        this(clientSocket, new RoutingHandler(router), clientIpAddress);
    }

    @Override
    public void run() {
        var parser = new HttpRequestParser();
        var writer = new HttpResponseWriter();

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
                HttpResponse response = handler.handle(request, clientIpAddress);
                keepAlive = !requestsClose(request.headers()) && !requestsClose(response.headers());

                writer.write(response, output, !keepAlive);
                long processingTime = System.currentTimeMillis() - requestArrivalTime;
                var responseLog = new HttpResponseLog(requestLog.getRequestId(), clientIpAddress, processingTime,
                        response);
                LoggerService.logRequestAndResponse(requestLog, responseLog);
            }
        } catch (IOException e) {
            if (!(e instanceof java.net.SocketException && "Socket closed".equalsIgnoreCase(e.getMessage()))) {
                System.getLogger(ClientHandler.class.getName())
                        .log(System.Logger.Level.WARNING, "Client connection failed", e);
            }
        }
    }

    /** A comma-separated Connection field can request closure in either message. */
    private static boolean requestsClose(HttpHeaders headers) {
        return headers.values("Connection").stream()
                .flatMap(value -> Arrays.stream(value.split(",")))
                .map(String::strip)
                .anyMatch("close"::equalsIgnoreCase);
    }
}
