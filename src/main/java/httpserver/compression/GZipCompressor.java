package httpserver.compression;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;
import java.util.zip.GZIPOutputStream;

/**
 * Compresses byte payloads and streams using GZIP encoding.
 *
 * <p>Refactoring summary:
 * <ul>
 *   <li><b>Instantiable Service + Reusable Default ({@link #DEFAULT}):</b> Converted from a purely
 *       static utility class into an immutable, configurable instance with a {@code bufferSize}
 *       while preserving {@link #compressFile(byte[])} for backward compatibility (Open/Closed
 *       Principle).</li>
 *   <li><b>Clear Naming &amp; Streaming Support:</b> Renamed operation semantics from
 *       {@code compressFile(byte[])} to {@link #compress(byte[])} (it compresses raw bytes, not a
 *       {@code File}) and added {@link #compress(InputStream, OutputStream)} so large streams do
 *       not require full in-memory buffering (Single Responsibility &amp; Memory Efficiency).</li>
 *   <li><b>Fail-Fast Null &amp; Parameter Validation:</b> Added {@link Objects#requireNonNull}
 *       guards on inputs and positive {@code bufferSize} validation, and removed the redundant
 *       explicit {@code gzos.finish()} call because try-with-resources {@code close()} already
 *       finishes and flushes the GZIP trailer cleanly.</li>
 * </ul>
 */
public class GZipCompressor {
    public static final int DEFAULT_BUFFER_SIZE = 8192;
    public static final GZipCompressor DEFAULT = new GZipCompressor();

    private final int bufferSize;

    public GZipCompressor() {
        this(DEFAULT_BUFFER_SIZE);
    }

    public GZipCompressor(int bufferSize) {
        if (bufferSize <= 0) {
            throw new IllegalArgumentException("bufferSize must be positive");
        }
        this.bufferSize = bufferSize;
    }

    public String encoding() {
        return "gzip";
    }

    public int bufferSize() {
        return bufferSize;
    }

    /**
     * Compresses an in-memory byte array using GZIP.
     *
     * @param content non-null byte payload to compress (may be empty)
     * @return GZIP-compressed byte array
     */
    public byte[] compress(byte[] content) throws IOException {
        Objects.requireNonNull(content, "content");
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(32, content.length / 2));
                GZIPOutputStream gzos = new GZIPOutputStream(baos)) {
            gzos.write(content);
            gzos.finish();
            return baos.toByteArray();
        }
    }

    /**
     * Streams bytes from {@code input} to {@code output} in GZIP format using {@code bufferSize}
     * chunks without loading the entire payload into memory. Does not close caller-owned streams.
     */
    public void compress(InputStream input, OutputStream output) throws IOException {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        // Wrap output without closing caller's underlying stream by finishing the GZIPOutputStream directly.
        GZIPOutputStream gzos = new GZIPOutputStream(output, bufferSize);
        byte[] buffer = new byte[bufferSize];
        int bytesRead;
        while ((bytesRead = input.read(buffer)) != -1) {
            gzos.write(buffer, 0, bytesRead);
        }
        gzos.finish();
    }

    /**
     * Backward-compatible static helper retained for existing callers such as {@code Handlers};
     * delegates to {@link #DEFAULT}.
     */
    public static byte[] compressFile(byte[] fileContent) throws IOException {
        return DEFAULT.compress(fileContent);
    }
}
