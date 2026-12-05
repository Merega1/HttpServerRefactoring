package httpserver.files;

import httpserver.compression.GZipCompressor;
import httpserver.http.HeadersDetector;
import httpserver.http.HttpMethod;
import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HandlersTest {

    @Test
    void pingHandlerReturnsPong() {
        var handlers = new Handlers();
        var request = HttpRequest.builder(HttpMethod.GET, "/ping", "HTTP/1.1").build();

        HttpResponse response = handlers.pingHandler(request);

        assertEquals(HttpStatus.OK, response.status());
        assertEquals("Pong", response.body().asText(StandardCharsets.UTF_8));
    }

    @Test
    void createFileHandlerCreatesFileReturnsEtagAndHandlesConflicts(@TempDir Path dir) {
        var etags = new InMemoryETagService();
        var handlers = newHandlers(dir, new RangeRequestHandler(), etags, new GZipTestCompressor());

        HttpResponse created = handlers.createFileHandler("notes.txt");
        assertEquals(HttpStatus.CREATED, created.status());
        assertEquals("File Created", created.body().asText(StandardCharsets.UTF_8));
        assertTrue(Files.exists(dir.resolve("notes.txt")));
        assertEquals(Optional.of("etag-notes.txt"), created.headers().firstValue("ETag"));

        HttpResponse conflictWithCachedTag = handlers.createFileHandler("notes.txt");
        assertEquals(HttpStatus.CONFLICT, conflictWithCachedTag.status());
        assertEquals(Optional.of("etag-notes.txt"), conflictWithCachedTag.headers().firstValue("ETag"));

        etags.clear();
        HttpResponse conflictWithoutCachedTag = handlers.createFileHandler("notes.txt");
        assertEquals(HttpStatus.CONFLICT, conflictWithoutCachedTag.status());
        assertTrue(conflictWithoutCachedTag.headers().firstValue("ETag").isEmpty());
    }

    @Test
    void rejectsBlankAndPathTraversalNamesAcrossFileOperations(@TempDir Path dir) throws IOException {
        var handlers = newHandlers(dir, new RangeRequestHandler(), new InMemoryETagService(), new GZipTestCompressor());
        var getReq = HttpRequest.builder(HttpMethod.GET, "/file/x", "HTTP/1.1").build();
        var updateReq = HttpRequest.builder(HttpMethod.UPDATE, "/update/x", "HTTP/1.1").text("data").build();

        assertEquals(HttpStatus.BAD_REQUEST, handlers.createFileHandler(null).status());
        assertEquals(HttpStatus.BAD_REQUEST, handlers.createFileHandler("   ").status());
        assertEquals(HttpStatus.BAD_REQUEST, handlers.createFileHandler("../escape.txt").status());
        assertEquals(HttpStatus.BAD_REQUEST, handlers.createFileHandler("bad\0name.txt").status());

        assertEquals(HttpStatus.BAD_REQUEST, handlers.getFileHandler(getReq, "../escape.txt").status());
        assertEquals(HttpStatus.BAD_REQUEST, handlers.updateFileHandler(updateReq, "../escape.txt").status());
    }

    @Test
    void getFileHandlerSupportsFullReadNotModifiedRangeZeroAndGzip(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("data.txt"), "abcdefghij", StandardCharsets.UTF_8);
        var etags = new InMemoryETagService();
        etags.generate(file);
        var handlers = newHandlers(dir, new RangeRequestHandler(), etags, new GZipTestCompressor());

        // 404 for missing file
        var getReq = HttpRequest.builder(HttpMethod.GET, "/file/missing.txt", "HTTP/1.1").build();
        assertEquals(HttpStatus.NOT_FOUND, handlers.getFileHandler(getReq, "missing.txt").status());

        // 304 Not Modified when If-None-Match matches
        var conditionalReq = HttpRequest.builder(HttpMethod.GET, "/file/data.txt", "HTTP/1.1")
                .header("If-None-Match", "etag-data.txt")
                .build();
        HttpResponse notModified = handlers.getFileHandler(conditionalReq, "data.txt");
        assertEquals(HttpStatus.NOT_MODIFIED, notModified.status());
        assertEquals(0, notModified.body().length());
        assertEquals(Optional.of("etag-data.txt"), notModified.headers().firstValue("ETag"));

        // 206 Partial Content for Range: bytes=0-0 (must NOT be ignored or gzipped)
        var zeroRangeReq = HttpRequest.builder(HttpMethod.GET, "/file/data.txt", "HTTP/1.1")
                .header("Range", "bytes=0-0")
                .header("Accept-Encoding", "gzip")
                .build();
        HttpResponse partial = handlers.getFileHandler(zeroRangeReq, "data.txt");
        assertEquals(HttpStatus.PARTIAL_CONTENT, partial.status());
        assertEquals(Optional.of("bytes 0-0/10"), partial.headers().firstValue("Content-Range"));
        assertTrue(partial.headers().firstValue("Content-Encoding").isEmpty());
        assertEquals("a", partial.body().asText(StandardCharsets.UTF_8));

        // 200 OK with gzip when Accept-Encoding lists gzip
        var gzipReq = HttpRequest.builder(HttpMethod.GET, "/file/data.txt", "HTTP/1.1")
                .header("Accept-Encoding", "deflate, gzip, br")
                .build();
        HttpResponse gzipped = handlers.getFileHandler(gzipReq, "data.txt");
        assertEquals(HttpStatus.OK, gzipped.status());
        assertEquals(Optional.of("gzip"), gzipped.headers().firstValue("Content-Encoding"));
        try (var gis = new GZIPInputStream(new ByteArrayInputStream(gzipped.body().bytes()))) {
            assertArrayEquals("abcdefghij".getBytes(StandardCharsets.UTF_8), gis.readAllBytes());
        }
    }

    @Test
    void getFileHandlerHandlesCompressionFailureAndStaleRangeGracefully(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("sample.txt"), "hello", StandardCharsets.UTF_8);

        // Stale range throws IllegalArgumentException -> falls back to full file 200 OK
        Handlers.RangeReader failingRangeReader = (path, range) -> {
            throw new IllegalArgumentException("stale");
        };
        var handlersWithFallback = newHandlers(dir, failingRangeReader, new InMemoryETagService(), new GZipTestCompressor());
        var rangeReq = HttpRequest.builder(HttpMethod.GET, "/file/sample.txt", "HTTP/1.1")
                .header("Range", "bytes=0-2")
                .build();
        HttpResponse fallbackResponse = handlersWithFallback.getFileHandler(rangeReq, "sample.txt");
        assertEquals(HttpStatus.OK, fallbackResponse.status());
        assertEquals("hello", fallbackResponse.body().asText(StandardCharsets.UTF_8));

        // Compression failure returns 500 Internal Server Error
        Handlers.ContentCompressor brokenCompressor = new Handlers.ContentCompressor() {
            @Override
            public String encoding() {
                return "gzip";
            }

            @Override
            public byte[] compress(byte[] content) throws IOException {
                throw new IOException("compression error");
            }
        };
        var handlersWithBrokenGzip = newHandlers(dir, new RangeRequestHandler(), new InMemoryETagService(), brokenCompressor);
        var gzipReq = HttpRequest.builder(HttpMethod.GET, "/file/sample.txt", "HTTP/1.1")
                .header("Accept-Encoding", "gzip")
                .build();
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR,
                handlersWithBrokenGzip.getFileHandler(gzipReq, "sample.txt").status());
    }

    @Test
    void updateFileHandlerAppendsUtf8ContentAndValidatesBodyAndExistence(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("log.txt"), "line1", StandardCharsets.UTF_8);
        var handlers = newHandlers(dir, new RangeRequestHandler(), new InMemoryETagService(), new GZipTestCompressor());

        var emptyBodyReq = HttpRequest.builder(HttpMethod.UPDATE, "/update/log.txt", "HTTP/1.1").build();
        assertEquals(HttpStatus.BAD_REQUEST, handlers.updateFileHandler(emptyBodyReq, "log.txt").status());

        var missingReq = HttpRequest.builder(HttpMethod.UPDATE, "/update/missing.txt", "HTTP/1.1").text("x").build();
        assertEquals(HttpStatus.NOT_FOUND, handlers.updateFileHandler(missingReq, "missing.txt").status());

        var validReq = HttpRequest.builder(HttpMethod.UPDATE, "/update/log.txt", "HTTP/1.1").text("line2").build();
        HttpResponse updated = handlers.updateFileHandler(validReq, "log.txt");
        assertEquals(HttpStatus.OK, updated.status());
        assertEquals(Optional.of("etag-log.txt"), updated.headers().firstValue("ETag"));
        assertEquals("line1\nline2", Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    void concurrentReadsExecuteCleanlyWithPerPathLocks(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("shared.txt"), "concurrent-content", StandardCharsets.UTF_8);
        var handlers = newHandlers(dir, new RangeRequestHandler(), new InMemoryETagService(), new GZipTestCompressor());
        var req = HttpRequest.builder(HttpMethod.GET, "/file/shared.txt", "HTTP/1.1").build();

        int threads = 8;
        var pool = Executors.newFixedThreadPool(threads);
        var startGate = new CountDownLatch(1);
        var doneGate = new CountDownLatch(threads);
        try {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    try {
                        startGate.await();
                        HttpResponse resp = handlers.getFileHandler(req, "shared.txt");
                        assertEquals(HttpStatus.OK, resp.status());
                        assertEquals("concurrent-content", resp.body().asText(StandardCharsets.UTF_8));
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    } finally {
                        doneGate.countDown();
                    }
                });
            }
            startGate.countDown();
            assertTrue(doneGate.await(5, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private static Handlers newHandlers(
            Path dir,
            Handlers.RangeReader rangeReader,
            Handlers.ETagService eTagService,
            Handlers.ContentCompressor compressor) {
        return new Handlers(dir, HeadersDetector.DEFAULT, rangeReader, eTagService, compressor);
    }

    private static final class InMemoryETagService implements Handlers.ETagService {
        private final Map<Path, String> tags = new ConcurrentHashMap<>();

        @Override
        public String generate(Path filePath) {
            String tag = "etag-" + filePath.getFileName();
            tags.put(filePath, tag);
            return tag;
        }

        @Override
        public boolean matches(Path filePath, String candidateETag) {
            return candidateETag.equals(tags.get(filePath));
        }

        @Override
        public Optional<String> getCached(Path filePath) {
            return Optional.ofNullable(tags.get(filePath));
        }

        void clear() {
            tags.clear();
        }
    }

    private static final class GZipTestCompressor implements Handlers.ContentCompressor {
        private final GZipCompressor compressor = new GZipCompressor();

        @Override
        public String encoding() {
            return compressor.encoding();
        }

        @Override
        public byte[] compress(byte[] content) throws IOException {
            return compressor.compress(content);
        }
    }
}
