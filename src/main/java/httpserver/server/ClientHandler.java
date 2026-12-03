package httpserver.server;

import httpserver.HttpRequestLog;
import httpserver.HttpResponseLog;
import httpserver.LoggerService;
import httpserver.http.HttpHeaders;
import httpserver.http.HttpParseException;
import httpserver.http.HttpRequest;
import httpserver.http.HttpRequestParser;
import httpserver.http.HttpResponse;
import httpserver.http.HttpResponseWriter;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class ClientHandler implements Runnable {
    private static final System.Logger LOGGER = System.getLogger(ClientHandler.class.getName());

    private final Socket clientSocket;
    private final RequestHandler handler;
    private final String clientIpAddress;

    /** Binds the accepted socket, request handler, and client IP to this connection task. */
    ClientHandler(Socket clientSocket, RequestHandler handler, String clientIpAddress) {
        this.clientSocket = clientSocket;
        this.handler = handler;
        this.clientIpAddress = clientIpAddress;
    }

    /** Processes requests on one socket and closes it when the exchange ends. */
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
                long requestStart = System.nanoTime();
                var requestLog = new HttpRequestLog(request, clientIpAddress, System.currentTimeMillis());
                HttpResponse response = handler.handle(request, clientIpAddress);
                keepAlive = !requestsClose(request.headers()) && !requestsClose(response.headers());

                writer.write(response, output, !keepAlive);
                long processingTime = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - requestStart);
                var responseLog = new HttpResponseLog(requestLog.getRequestId(), clientIpAddress, processingTime, response);
                LoggerService.logRequestAndResponse(requestLog, responseLog);
            }
        } catch (SocketTimeoutException e) {
            LOGGER.log(System.Logger.Level.DEBUG, "Connection timed out", e);
        } catch (IOException e) {
            LOGGER.log(System.Logger.Level.DEBUG, "Connection ended", e);
        }
    }

    /** Checks the Connection header values for a case-insensitive close token. */
    private static boolean requestsClose(HttpHeaders headers) {
        return headers.values("Connection").stream()
                .flatMap(value -> Arrays.stream(value.split(",")))
                .anyMatch(option -> option.strip().equalsIgnoreCase("close"));
    }
}
