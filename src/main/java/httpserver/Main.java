package httpserver;

import httpserver.files.Handlers;
import httpserver.http.HttpMethod;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;
import httpserver.routing.Router;
import httpserver.server.HttpServer;

import java.io.IOException;

public class Main {
    public static void main(String[] args) {
        Router router = createRouter(new Handlers());

        HttpServer server = new HttpServer(45321, router);
        try {
            server.start();
            Runtime.getRuntime().addShutdownHook(new Thread(
                    () -> server.stop().toCompletableFuture().join(), "http-server-shutdown"));
            System.out.println("Server started on port " + server.localPort());
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** Registers the same file routes for the command line and desktop server. */
    public static Router createRouter(Handlers handlers) {
        Router router = new Router();

        router.addRoute(HttpMethod.POST, "/create/{filename}",
                (request, parameters) -> handlers.createFileHandler(parameters.get("filename")));
        router.addRoute(HttpMethod.GET, "/file/{filename}", (request, parameters) -> {
            try {
                return handlers.getFileHandler(request, parameters.get("filename"));
            } catch (IOException e) {
                return HttpResponse.builder(HttpStatus.INTERNAL_SERVER_ERROR)
                        .text("An error occurred: " + e.getMessage())
                        .build();
            }
        });
        router.addRoute(HttpMethod.UPDATE, "/update/{filename}",
                (request, parameters) -> handlers.updateFileHandler(request, parameters.get("filename")));

        return router;
    }
}
