package httpserver;

import httpserver.http.HttpHeaders;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Inspects and parses HTTP request headers into typed domain values.
 *
 * <p>Refactoring summary:
 * <ul>
 *   <li><b>Value Object Pattern ({@link ByteRange}):</b> Replaced raw {@code long[]} and duplicate
 *       range-parsing logic (previously split between {@code detectRange} and {@code Utilities.parseRange})
 *       with an immutable, self-validating {@link ByteRange} record (DRY / Single Source of Truth).</li>
 *   <li><b>Eliminating Temporal Coupling &amp; Primitive Obsession:</b> Added {@code extract*} methods
 *       returning {@link Optional} values so callers do not have to call a {@code boolean} check and
 *       then re-fetch and re-parse the same header string.</li>
 *   <li><b>Bug Fixes:</b> Switched range parsing from {@code Integer.parseInt} to {@code Long.parseLong}
 *       (prevents 2 GB overflow), used {@code split("-", -1)} so open-ended ranges like {@code bytes=5-}
 *       work and {@code bytes=-} is rejected, and parsed comma-separated {@code Accept-Encoding} and
 *       {@code Connection} token lists per HTTP semantics.</li>
 *   <li><b>Backward Compatibility (Open/Closed Principle):</b> Retained legacy {@code detect*} and
 *       {@code isPersistantConnection} methods as delegating wrappers so existing callers such as
 *       {@code ClientHandler} continue working untouched.</li>
 * </ul>
 */
public class HeadersDetector {
    /**
     * Reusable stateless instance to avoid repeated {@code new HeadersDetector()} allocations.
     */
    public static final HeadersDetector DEFAULT = new HeadersDetector();

    /**
     * Value Object representing an inclusive HTTP byte range [{@code start}, {@code end}].
     * Enforces valid range invariants at construction time.
     */
    public record ByteRange(long start, long end) {
        public ByteRange {
            if (start < 0 || end < start) {
                throw new IllegalArgumentException(
                        "Invalid byte range: start=" + start + ", end=" + end);
            }
        }

        public long length() {
            return end - start + 1;
        }

        public String toContentRangeHeader(long totalFileSize) {
            return "bytes " + start + "-" + end + "/" + totalFileSize;
        }
    }

    /**
     * Changed: Renamed and upgraded from exact {@code "keep-alive"} matching to comma-separated
     * token parsing (e.g., {@code "keep-alive, upgrade"}).
     * Why: Fixes typo ("Persistant" -> "Persistent") and handles multi-token Connection headers.
     * Principle: Correctness &amp; Information Expert.
     */
    public boolean isPersistentConnection(HttpHeaders headers) {
        Objects.requireNonNull(headers, "headers");
        return headers.values("Connection").stream()
                .flatMap(value -> Arrays.stream(value.split(",")))
                .map(token -> token.strip().toLowerCase(Locale.ROOT))
                .anyMatch("keep-alive"::equals);
    }

    /**
     * Legacy misspelled alias kept for backward compatibility with {@code ClientHandler};
     * delegates to {@link #isPersistentConnection(HttpHeaders)}.
     */
    public boolean isPersistantConnection(HttpHeaders headers) {
        return isPersistentConnection(headers);
    }

    /**
     * Changed: Returns {@link Optional}{@code <String>} with the trimmed header value instead of a
     * {@code boolean} gated on magic check {@code length() > 1}.
     * Why: Eliminates temporal coupling (caller no longer re-fetches {@code If-None-Match}) and avoids
     * rejecting valid 1-character ETags or accepting whitespace-only strings.
     * Principle: Tell, Don't Ask / Eliminating Temporal Coupling.
     */
    public Optional<String> extractIfNoneMatch(HttpHeaders headers) {
        Objects.requireNonNull(headers, "headers");
        return headers.firstValue("If-None-Match")
                .map(String::strip)
                .filter(value -> !value.isEmpty());
    }

    /**
     * Retained for backward compatibility; delegates to {@link #extractIfNoneMatch(HttpHeaders)}.
     */
    public boolean detectIfNoneMatch(HttpHeaders headers) {
        return extractIfNoneMatch(headers).isPresent();
    }

    /**
     * Changed: Parses comma-separated {@code Accept-Encoding} tokens and optional {@code ;q=...}
     * weights instead of requiring the entire header to equal {@code "gzip"}.
     * Why: Standard browsers/clients send headers like {@code "gzip, deflate, br"}; exact equality
     * falsely skipped compression. Rejects explicit {@code q=0}.
     */
    public boolean supportsGzipEncoding(HttpHeaders headers) {
        Objects.requireNonNull(headers, "headers");
        return headers.values("Accept-Encoding").stream()
                .flatMap(value -> Arrays.stream(value.split(",")))
                .map(String::strip)
                .anyMatch(HeadersDetector::isEnabledGzipToken);
    }

    /**
     * Retained for backward compatibility; delegates to {@link #supportsGzipEncoding(HttpHeaders)}.
     */
    public boolean detectAcceptEncoding(HttpHeaders headers) {
        return supportsGzipEncoding(headers);
    }

    /**
     * Changed: Single unified parser returning {@link Optional}{@code <ByteRange>} validated against
     * {@code fileSize}.
     * Why: Consolidates duplicate logic previously split between {@code detectRange} and
     * {@code Utilities.parseRange} (DRY), fixes {@code Integer.parseInt} 2 GB overflow, fixes
     * {@code split("-")} dropping trailing empty strings on open-ended ranges like {@code bytes=5-},
     * supports suffix ranges ({@code bytes=-N}), and replaces the broken {@code {0, 0}} sentinel
     * (which ignored valid {@code bytes=0-0} requests).
     * Pattern/Principle: Value Object &amp; DRY (Single Source of Truth).
     */
    public Optional<ByteRange> extractRange(HttpHeaders headers, long fileSize) {
        Objects.requireNonNull(headers, "headers");
        if (fileSize <= 0) {
            return Optional.empty();
        }
        return parseRawRangeBounds(headers).flatMap(raw -> resolveAgainstFileSize(raw, fileSize));
    }

    /**
     * Retained for backward compatibility; checks syntactic validity of the {@code Range} header.
     */
    public boolean detectRange(HttpHeaders headers) {
        Objects.requireNonNull(headers, "headers");
        return parseRawRangeBounds(headers).isPresent();
    }

    private static boolean isEnabledGzipToken(String token) {
        if (token.isEmpty()) {
            return false;
        }
        String[] parts = token.split(";");
        String coding = parts[0].strip().toLowerCase(Locale.ROOT);
        if (!"gzip".equals(coding)) {
            return false;
        }
        for (int i = 1; i < parts.length; i++) {
            String param = parts[i].strip().toLowerCase(Locale.ROOT);
            if (param.startsWith("q=")) {
                try {
                    return Double.parseDouble(param.substring(2).strip()) > 0.0;
                } catch (NumberFormatException e) {
                    return false;
                }
            }
        }
        return true;
    }

    private static Optional<RawRangeBounds> parseRawRangeBounds(HttpHeaders headers) {
        Optional<String> header = headers.firstValue("Range");
        if (header.isEmpty()) {
            return Optional.empty();
        }
        String range = header.get().strip();
        if (!range.startsWith("bytes=")) {
            return Optional.empty();
        }
        String spec = range.substring("bytes=".length()).strip();
        // Use limit -1 so "5-" preserves the empty end part and "-" yields two empty parts.
        String[] parts = spec.split("-", -1);
        if (parts.length != 2) {
            return Optional.empty();
        }
        String startPart = parts[0].strip();
        String endPart = parts[1].strip();
        if (startPart.isEmpty() && endPart.isEmpty()) {
            return Optional.empty();
        }
        try {
            Long start = startPart.isEmpty() ? null : Long.parseLong(startPart);
            Long end = endPart.isEmpty() ? null : Long.parseLong(endPart);
            if ((start != null && start < 0) || (end != null && end < 0)) {
                return Optional.empty();
            }
            return Optional.of(new RawRangeBounds(start, end));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static Optional<ByteRange> resolveAgainstFileSize(RawRangeBounds raw, long fileSize) {
        long start;
        long end;
        if (raw.start() == null) {
            // Suffix-byte-range-spec: bytes=-N (last N bytes of the file).
            long suffixLength = raw.end();
            if (suffixLength <= 0) {
                return Optional.empty();
            }
            start = Math.max(0L, fileSize - suffixLength);
            end = fileSize - 1;
        } else {
            start = raw.start();
            end = raw.end() == null ? fileSize - 1 : Math.min(raw.end(), fileSize - 1);
        }
        if (start >= fileSize || end < start) {
            return Optional.empty();
        }
        return Optional.of(new ByteRange(start, end));
    }

    private record RawRangeBounds(Long start, Long end) {}
}
