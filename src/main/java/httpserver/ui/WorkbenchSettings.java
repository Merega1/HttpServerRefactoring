package httpserver.ui;

import java.nio.file.Path;
import java.util.Objects;

/** Values used to create the next server run. */
record WorkbenchSettings(int port, int workers, int queueCapacity, int requestsPerMinute, Path folder) {
    WorkbenchSettings {
        if (port < 1 || port > 65_535 || workers < 1 || workers > 256
                || queueCapacity < 1 || queueCapacity > 10_000
                || requestsPerMinute < 1 || requestsPerMinute > 100_000) {
            throw new IllegalArgumentException("Port must be 1–65535; workers 1–256; queue 1–10000; requests/min 1–100000");
        }
        folder = Objects.requireNonNull(folder, "folder").toAbsolutePath().normalize();
    }

    static WorkbenchSettings defaults() {
        return new WorkbenchSettings(45321, 8, 32, 20, Path.of(System.getProperty("user.dir")));
    }

    String endpoint() {
        return "http://127.0.0.1:" + port;
    }
}
