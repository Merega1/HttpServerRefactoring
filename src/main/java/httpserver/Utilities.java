package httpserver;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class Utilities {

    private static final DateTimeFormatter TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).withZone(ZoneOffset.UTC);

    /** Formats epoch milliseconds as a UTC log timestamp. */
    public static String formatTimestamp(long timestamp) {
        return TIMESTAMP_FORMAT.format(Instant.ofEpochMilli(timestamp));
    }

    public static String formatProcessingTime(long processingTimeMillis) {
        return processingTimeMillis + " ms";
    }
    public static long[] parseRange(String rangeHeader, long fileSize) {
        if (rangeHeader == null || !rangeHeader.startsWith("bytes=")) {
            return new long[]{0, 0};
        }

        String rangePart = rangeHeader.substring(6).strip();
        String[] parts = rangePart.split("-");
        if (parts.length != 2) {
            return new long[]{0, 0};
        }

        try {
            long start = parts[0].isEmpty() ? 0 : Long.parseLong(parts[0]);
            long end = parts[1].isEmpty() ? fileSize - 1 : Long.parseLong(parts[1]);


            if (start < 0 || start > end || end >= fileSize) {
                return new long[]{0, 0};
            }

            return new long[]{start, end};
        } catch (NumberFormatException e) {
            return new long[]{0, 0};
        }
    }

}
