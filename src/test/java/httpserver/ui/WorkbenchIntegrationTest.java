package httpserver.ui;

import httpserver.Main;
import httpserver.files.Handlers;
import httpserver.http.HttpMethod;
import httpserver.server.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkbenchIntegrationTest {
    @TempDir Path temp;

    @Test
    void settingsAndEventHistorySurviveReopeningTheStore() throws Exception {
        var saved = new WorkbenchSettings(56321, 3, 5, 37, temp);
        var first = new WorkbenchSettingsStore(temp.resolve("app"));
        first.save(saved);
        first.appendEvents(List.of("server started", "request completed"));

        var reopened = new WorkbenchSettingsStore(temp.resolve("app"));
        assertEquals(saved, reopened.load());
        assertEquals(List.of("server started", "request completed"), reopened.recentEvents());
        assertThrows(IllegalArgumentException.class, () -> new WorkbenchSettings(70000, 3, 5, 37, temp));
    }

    @Test
    void realRequestsUpdateServerMetricsAndEmitEvents() throws Exception {
        Files.writeString(temp.resolve("hello.txt"), "real file");
        var server = new HttpServer(0, Main.createRouter(new Handlers(temp)));
        var events = new LinkedBlockingQueue<HttpServer.RequestEvent>();
        server.addRequestListener(events::add);
        try {
            server.start();
            String endpoint = "http://127.0.0.1:" + server.localPort();
            assertEquals(0, server.metrics().requests());
            assertEquals(8, server.metrics().maxWorkers());
            assertEquals(32, server.metrics().queueCapacity());

            var found = WorkbenchHttpClient.send(endpoint, HttpMethod.GET, "/file/hello.txt",
                    List.of(), "");
            assertEquals(200, found.status());
            assertEquals("real file", found.body());
            assertEquals("real file".getBytes(java.nio.charset.StandardCharsets.UTF_8).length, found.bodyBytes());

            var missing = WorkbenchHttpClient.send(endpoint, HttpMethod.GET, "/file/missing.txt",
                    List.of(), "");
            assertEquals(404, missing.status());
            assertEquals(2, server.metrics().requests());
            assertEquals(200, events.poll(3, TimeUnit.SECONDS).status());
            assertEquals(404, events.poll(3, TimeUnit.SECONDS).status());
        } finally {
            server.stop().toCompletableFuture().get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void updateUsesTheProjectsCustomMethodAndUtf8ByteLength() throws Exception {
        Files.writeString(temp.resolve("note.txt"), "start");
        var server = new HttpServer(0, Main.createRouter(new Handlers(temp)));
        try {
            server.start();
            String address = "http://127.0.0.1:" + server.localPort();
            var response = WorkbenchHttpClient.send(address, HttpMethod.UPDATE,
                    "/update/note.txt", List.of(), "café");
            assertEquals(200, response.status());
            assertEquals("start\ncafé", Files.readString(temp.resolve("note.txt")));
            assertTrue(server.metrics().uptimeMillis() >= 0);
        } finally {
            server.stop().toCompletableFuture().get(5, TimeUnit.SECONDS);
        }
    }
}
