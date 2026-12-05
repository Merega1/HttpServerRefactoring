package httpserver.ui;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Properties;

/** Single owner of the persisted desktop settings and recent event history. */
final class WorkbenchSettingsStore {
    static final WorkbenchSettingsStore INSTANCE = new WorkbenchSettingsStore(
            Path.of(System.getProperty("httpserver.workbench.home",
                    Path.of(System.getProperty("user.home"), ".http-workbench").toString())));

    private final Path directory;

    WorkbenchSettingsStore(Path directory) {
        this.directory = directory;
    }

    /** Loads the last saved settings, or defaults on a first launch. */
    synchronized WorkbenchSettings load() throws IOException {
        Path file = directory.resolve("settings.properties");
        if (!Files.exists(file)) {
            return WorkbenchSettings.defaults();
        }
        var properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
            return new WorkbenchSettings(
                    Integer.parseInt(properties.getProperty("port")),
                    Integer.parseInt(properties.getProperty("workers")),
                    Integer.parseInt(properties.getProperty("queueCapacity")),
                    Integer.parseInt(properties.getProperty("requestsPerMinute")),
                    Path.of(properties.getProperty("folder")));
        } catch (IllegalArgumentException | NullPointerException error) {
            throw new IOException("Saved settings are invalid: " + error.getMessage(), error);
        }
    }

    /** Replaces the settings file atomically where the filesystem supports it. */
    synchronized void save(WorkbenchSettings settings) throws IOException {
        if (!Files.isDirectory(settings.folder())) {
            throw new IOException("Serving folder does not exist: " + settings.folder());
        }
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "settings-", ".tmp");
        try {
            var properties = new Properties();
            properties.setProperty("port", Integer.toString(settings.port()));
            properties.setProperty("workers", Integer.toString(settings.workers()));
            properties.setProperty("queueCapacity", Integer.toString(settings.queueCapacity()));
            properties.setProperty("requestsPerMinute", Integer.toString(settings.requestsPerMinute()));
            properties.setProperty("folder", settings.folder().toString());
            try (OutputStream output = Files.newOutputStream(temporary)) {
                properties.store(output, "HTTP Workbench settings");
            }
            Path destination = directory.resolve("settings.properties");
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException error) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** Reads only the most recent event lines for the Logs page. */
    synchronized List<String> recentEvents() throws IOException {
        Path file = directory.resolve("events.log");
        if (!Files.exists(file)) {
            return List.of();
        }
        List<String> lines = Files.readAllLines(file);
        return lines.subList(Math.max(0, lines.size() - 300), lines.size());
    }

    /** Persists a batch of server events without doing disk I/O in request workers. */
    synchronized void appendEvents(List<String> events) throws IOException {
        if (events.isEmpty()) {
            return;
        }
        Files.createDirectories(directory);
        Path file = directory.resolve("events.log");
        if (Files.exists(file) && Files.size(file) > 2_000_000) {
            Files.move(file, directory.resolve("events.previous.log"), StandardCopyOption.REPLACE_EXISTING);
        }
        Files.write(file, events, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
