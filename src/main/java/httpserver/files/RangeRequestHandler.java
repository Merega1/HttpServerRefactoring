package httpserver.files;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

import httpserver.http.HeadersDetector.ByteRange;

/**
 * Reads byte slices from regular files for HTTP {@code 206 Partial Content}
 * responses.
 *
 * <p>
 * Refactoring summary:
 * <ul>
 * <li><b>Dependency Inversion &amp; Strategy Pattern
 * ({@link Handlers.RangeReader}):</b> Implements
 * {@link Handlers.RangeReader} so {@code Handlers} depends on an abstraction
 * rather than
 * instantiating {@code new RangeRequestHandler()} directly, enabling unit
 * testing with fakes.</li>
 * <li><b>Value Object ({@link ByteRange}) &amp; NIO Migration:</b> Replaced
 * primitive
 * {@code (String, long, long)} + legacy {@code File}/{@code RandomAccessFile}
 * with
 * {@link Path}, {@link ByteRange}, and {@link FileChannel} for cleaner
 * resource/error semantics
 * and reliable channel reads.</li>
 * <li><b>Bug &amp; Safety Fixes:</b> Fixed the off-by-one bounds bug
 * ({@code end > file.length()}
 * allowed {@code end == file.length()}, which caused {@code EOFException} in
 * {@code readFully});
 * now enforces {@code end >= fileSize}. Added a {@code maxChunkBytes} guard to
 * prevent integer
 * overflow and excessive heap allocation  when sizing {@code byte[]}.</li>
 * </ul>
 */
public class RangeRequestHandler implements Handlers.RangeReader {
    /**
     * Conservative default limit (64 MiB) to prevent OOM and {@code int} array-size
     * overflow.
     */
    public static final int DEFAULT_MAX_CHUNK_BYTES = 64 * 1024 * 1024;

    private final int maxChunkBytes;

    public RangeRequestHandler() {
        this(DEFAULT_MAX_CHUNK_BYTES);
    }

    public RangeRequestHandler(int maxChunkBytes) {
        if (maxChunkBytes <= 0) {
            throw new IllegalArgumentException("maxChunkBytes must be positive");
        }
        this.maxChunkBytes = maxChunkBytes;
    }

    /**
     * Changed: Added {@link Path} + {@link ByteRange} overload using
     * FileChannel.
     * Why: Eliminates Primitive Obsession, validates bounds with
     * end >= fileSize (fixing
     * off-by-one EOF bug), guards against  int overflow on
     * new byte[(int) chunkSize],
     * and loops on FileChannel#read(ByteBuffer, long) to handle short reads
     * cleanly.
     * Pattern/Principle: Value Object, Fail-Fast Validation, Strategy
     * implementation.
     */
    @Override
    public byte[] readRange(Path filePath, ByteRange range) throws IOException {
        Objects.requireNonNull(filePath, "filePath");
        Objects.requireNonNull(range, "range");

        if (!Files.isRegularFile(filePath)) {
            throw new IllegalArgumentException("File does not exist or is not a regular file: " + filePath);
        }

        long fileSize = Files.size(filePath);
        // Fixed off-by-one: valid 0-indexed inclusive range requires end < fileSize.
        if (range.end() >= fileSize) {
            throw new IllegalArgumentException(
                    "Requested range " + range + " exceeds file size " + fileSize);
        }

        long chunkSize = range.length();
        if (chunkSize > maxChunkBytes) {
            throw new IllegalArgumentException(
                    "Requested range size " + chunkSize + " exceeds max chunk limit " + maxChunkBytes);
        }

        byte[] chunk = new byte[(int) chunkSize];
        ByteBuffer buffer = ByteBuffer.wrap(chunk);
        long position = range.start();

        try (FileChannel channel = FileChannel.open(filePath, StandardOpenOption.READ)) {
            while (buffer.hasRemaining()) {
                int bytesRead = channel.read(buffer, position);
                if (bytesRead == -1) {
                    throw new EOFException("Unexpected EOF while reading range " + range);
                }
                position += bytesRead;
            }
        }
        return chunk;
    }

    /**
     * Retained for backward compatibility with legacy primitive-argument callers;
     * delegates to readRange(Path, ByteRange).
     */
    public byte[] handleRangeRequest(String filePath, long start, long end) throws IOException {
        Objects.requireNonNull(filePath, "filePath");
        return readRange(Path.of(filePath), new ByteRange(start, end));
    }
}
