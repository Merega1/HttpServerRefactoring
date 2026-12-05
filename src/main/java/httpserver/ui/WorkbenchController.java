package httpserver.ui;

import httpserver.Main;
import httpserver.files.Handlers;
import httpserver.http.HttpMethod;
import httpserver.server.HttpServer;
import httpserver.server.RateLimiter;
import httpserver.server.RateLimitingHandler;
import httpserver.server.RoutingHandler;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.LongProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

/** Coordinates the live server and IO operations shared by all workbench pages. */
final class WorkbenchController implements AutoCloseable {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final WorkbenchSettingsStore store;
    private final ExecutorService io = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "http-workbench-io");
        return thread;
    });
    private final ExecutorService network = Executors.newSingleThreadExecutor(task ->
            new Thread(task, "http-workbench-http"));
    private final ObjectProperty<WorkbenchSettings> settings;
    private final ObjectProperty<HttpServer.Metrics> metrics;
    private final ObjectProperty<Path> activeFolder;
    private final IntegerProperty requestsPerSecond = new SimpleIntegerProperty(0);
    private final LongProperty sampleNumber = new SimpleLongProperty(0);
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    private final StringProperty notice = new SimpleStringProperty("");
    private final ObservableList<String> events = FXCollections.observableArrayList();
    private final Deque<String> pendingEvents = new ArrayDeque<>();
    private final Timeline sampler;
    private HttpServer server;
    private volatile HttpServer startingServer;
    private long previousRequests;
    private volatile boolean closed;

    WorkbenchController() {
        this(WorkbenchSettingsStore.INSTANCE);
    }

    WorkbenchController(WorkbenchSettingsStore store) {
        this.store = store;
        WorkbenchSettings defaults = WorkbenchSettings.defaults();
        settings = new SimpleObjectProperty<>(defaults);
        activeFolder = new SimpleObjectProperty<>(defaults.folder());
        metrics = new SimpleObjectProperty<>(stoppedMetrics(defaults));
        busy.set(true);
        notice.set("Loading settings...");
        io.execute(() -> {
            WorkbenchSettings loaded = defaults;
            List<String> history = List.of();
            String errorMessage = "";
            try {
                loaded = store.load();
                history = store.recentEvents();
            } catch (IOException error) {
                errorMessage = "Could not load preferences/history: " + message(error);
            }
            WorkbenchSettings saved = loaded;
            List<String> recent = history;
            String problem = errorMessage;
            Platform.runLater(() -> {
                if (closed) return;
                settings.set(saved);
                activeFolder.set(saved.folder());
                metrics.set(stoppedMetrics(saved));
                events.setAll(recent);
                notice.set(problem);
                busy.set(false);
            });
        });
        sampler = new Timeline(new KeyFrame(Duration.seconds(1), event -> sample()));
        sampler.setCycleCount(Timeline.INDEFINITE);
        sampler.play();
    }

    ObjectProperty<WorkbenchSettings> settingsProperty() { return settings; }
    ObjectProperty<Path> activeFolderProperty() { return activeFolder; }
    ObjectProperty<HttpServer.Metrics> metricsProperty() { return metrics; }
    IntegerProperty requestsPerSecondProperty() { return requestsPerSecond; }
    LongProperty sampleNumberProperty() { return sampleNumber; }
    BooleanProperty busyProperty() { return busy; }
    StringProperty noticeProperty() { return notice; }
    ObservableList<String> events() { return events; }

    String endpoint() {
        return server != null && server.isRunning()
                ? "http://127.0.0.1:" + server.localPort() : settings.get().endpoint();
    }

    /** Saves validated settings and makes them available to the next server start. */
    void save(WorkbenchSettings updated) {
        if (busy.get() || closed) return;
        busy.set(true);
        io.execute(() -> {
            try {
                store.save(updated);
                Platform.runLater(() -> {
                    settings.set(updated);
                    if (server == null) {
                        metrics.set(stoppedMetrics(updated));
                        activeFolder.set(updated.folder());
                    }
                    notice.set(server == null ? "Settings saved." : "Saved. Restart the server to apply changes.");
                    record("Settings saved for " + updated.folder());
                    busy.set(false);
                });
            } catch (IOException error) {
                Platform.runLater(() -> {
                    notice.set(message(error));
                    busy.set(false);
                });
            }
        });
    }

    /** Binds a server using the saved settings and the same routes as the CLI. */
    void start() {
        if (busy.get() || closed || server != null) return;
        busy.set(true);
        notice.set("Starting server…");
        WorkbenchSettings selected = settings.get();
        io.execute(() -> {
            HttpServer created = null;
            try {
                if (closed) return;
                if (!Files.isDirectory(selected.folder())) {
                    throw new IOException("Serving folder does not exist: " + selected.folder());
                }
                var routing = new RoutingHandler(Main.createRouter(new Handlers(selected.folder())));
                var limited = new RateLimitingHandler(routing,
                        new RateLimiter(selected.requestsPerMinute(), java.time.Duration.ofMinutes(1)));
                created = new HttpServer(selected.port(), limited, selected.workers(), selected.queueCapacity());
                startingServer = created;
                created.addRequestListener(event -> record(format(event)));
                created.start();
                HttpServer running = created;
                if (closed) {
                    running.stop();
                    return;
                }
                Platform.runLater(() -> {
                    if (closed) {
                        return;
                    }
                    server = running;
                    startingServer = null;
                    activeFolder.set(selected.folder());
                    previousRequests = 0;
                    requestsPerSecond.set(0);
                    metrics.set(running.metrics());
                    notice.set("Serving " + selected.folder());
                    record("Server started on " + endpoint());
                    busy.set(false);
                });
            } catch (Exception error) {
                if (created != null) created.stop();
                startingServer = null;
                Platform.runLater(() -> {
                    notice.set("Could not start: " + message(error));
                    record("Start failed: " + message(error));
                    busy.set(false);
                });
            }
        });
    }

    /** Closes the listener and active connections on a background thread. */
    void stop() {
        if (busy.get() || server == null || closed) return;
        busy.set(true);
        notice.set("Stopping server…");
        HttpServer stopping = server;
        io.execute(() -> {
            stopping.stop().toCompletableFuture().join();
            Platform.runLater(() -> {
                if (server == stopping) server = null;
                activeFolder.set(settings.get().folder());
                metrics.set(stoppedMetrics(settings.get()));
                requestsPerSecond.set(0);
                notice.set("Server stopped.");
                record("Server stopped");
                busy.set(false);
            });
        });
    }

    /** Sends a real HTTP/1.1 request without blocking JavaFX. */
    void send(HttpMethod method, String target, List<WorkbenchHttpClient.Header> headers, String body,
              Consumer<WorkbenchHttpClient.Result> success, Consumer<String> failure) {
        if (closed) return;
        String address = endpoint();
        CompletableFuture.supplyAsync(() -> {
            try {
                return WorkbenchHttpClient.send(address, method, target, headers, body);
            } catch (Exception error) {
                throw new CompletionException(error);
            }
        }, network).whenComplete((response, error) -> Platform.runLater(() -> {
            if (closed) return;
            if (error == null) success.accept(response);
            else failure.accept(message(error.getCause() == null ? error : error.getCause()));
        }));
    }

    record DirectoryEntry(Path path, boolean directory) {}

    /** Reads names and file metadata once in the background, before the cells render. */
    void list(Path selected, Consumer<List<DirectoryEntry>> success, Consumer<String> failure) {
        if (closed) return;
        Path root = activeFolder.get();
        io.execute(() -> {
            try {
                Path safeRoot = root.toRealPath();
                Path safeFolder = selected.toRealPath();
                if (!safeFolder.startsWith(safeRoot) || !Files.isDirectory(safeFolder)) {
                    throw new IOException("Choose a folder inside " + root);
                }
                List<DirectoryEntry> children;
                try (var stream = Files.list(safeFolder)) {
                    children = stream.map(path -> new DirectoryEntry(path, Files.isDirectory(path)))
                            .sorted(Comparator.comparing((DirectoryEntry entry) -> !entry.directory())
                                    .thenComparing(entry -> entry.path().getFileName().toString(),
                                            String.CASE_INSENSITIVE_ORDER)).toList();
                }
                Platform.runLater(() -> success.accept(children));
            } catch (IOException error) {
                Platform.runLater(() -> failure.accept(message(error)));
            }
        });
    }

    private void sample() {
        HttpServer current = server;
        if (current != null) {
            HttpServer.Metrics latest = current.metrics();
            if (latest.state() == HttpServer.State.STOPPED) {
                server = null;
                activeFolder.set(settings.get().folder());
                metrics.set(stoppedMetrics(settings.get()));
                requestsPerSecond.set(0);
                record("Server stopped");
            } else {
                metrics.set(latest);
                long delta = Math.max(0, latest.requests() - previousRequests);
                requestsPerSecond.set((int) Math.min(Integer.MAX_VALUE, delta));
                previousRequests = latest.requests();
            }
        }
        sampleNumber.set(sampleNumber.get() + 1);
        flushEvents();
    }

    private void record(String event) {
        synchronized (pendingEvents) {
            if (pendingEvents.size() >= 2_000) pendingEvents.removeFirst();
            pendingEvents.addLast("[" + CLOCK.format(LocalDateTime.now()) + "] "
                    + event.replace('\r', ' ').replace('\n', ' '));
        }
    }

    private static String format(HttpServer.RequestEvent event) {
        String clock = CLOCK.format(LocalDateTime.ofInstant(event.time(), ZoneId.systemDefault()));
        return event.method() + " " + event.target() + "  " + event.status() + "  "
                + event.durationMillis() + " ms  " + event.clientIp() + "  at " + clock;
    }

    private void flushEvents() {
        var batch = new ArrayList<String>();
        synchronized (pendingEvents) {
            while (batch.size() < 500 && !pendingEvents.isEmpty()) {
                batch.add(pendingEvents.removeFirst());
            }
        }
        if (batch.isEmpty()) return;
        var recent = new ArrayList<>(events);
        recent.addAll(batch);
        events.setAll(recent.subList(Math.max(0, recent.size() - 300), recent.size()));
        io.execute(() -> {
            try {
                store.appendEvents(batch);
            } catch (IOException error) {
                Platform.runLater(() -> notice.set("Could not write logs: " + message(error)));
            }
        });
    }

    private static HttpServer.Metrics stoppedMetrics(WorkbenchSettings saved) {
        return new HttpServer.Metrics(HttpServer.State.STOPPED, saved.port(), 0, saved.workers(),
                0, saved.queueCapacity(), 0, 0, 0);
    }

    private static String message(Throwable error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    /** Stops any running server when the window closes. */
    @Override public void close() {
        if (closed) return;
        closed = true;
        sampler.stop();
        HttpServer running = server;
        flushEvents();
        io.execute(() -> {
            if (startingServer != null) startingServer.stop().toCompletableFuture().join();
            if (running != null) running.stop().toCompletableFuture().join();
        });
        network.shutdown();
        io.shutdown();
    }
}
