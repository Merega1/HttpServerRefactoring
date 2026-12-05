package httpserver;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UtilitiesTest {
    @Test
    void formatsTimestampsAsUtcAcrossConcurrentWorkers() throws Exception {
        Map<Long, String> timestamps = Map.of(
                -1L, "1969-12-31 23:59:59.999",
                0L, "1970-01-01 00:00:00.000",
                Instant.parse("2024-02-29T12:34:56.007Z").toEpochMilli(), "2024-02-29 12:34:56.007",
                Instant.parse("2031-10-02T23:45:01.210Z").toEpochMilli(), "2031-10-02 23:45:01.210");
        int workerCount = 8;
        var start = new CyclicBarrier(workerCount);
        var workers = Executors.newFixedThreadPool(workerCount);
        var tasks = new ArrayList<Future<Void>>();
        try {
            for (int i = 0; i < workerCount; i++) {
                tasks.add(workers.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    for (int repetition = 0; repetition < 256; repetition++) {
                        timestamps.forEach((epochMillis, expected) ->
                                assertEquals(expected, Utilities.formatTimestamp(epochMillis)));
                    }
                    return null;
                }));
            }
            for (var task : tasks) {
                task.get(5, TimeUnit.SECONDS);
            }
        } finally {
            workers.shutdownNow();
        }
    }
}
