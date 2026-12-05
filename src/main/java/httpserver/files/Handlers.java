package httpserver.files;

import httpserver.compression.GZipCompressor;
import httpserver.http.HeadersDetector;
import httpserver.http.HttpHeaders;
import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;
import httpserver.http.HeadersDetector.ByteRange;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class Handlers {
    private final Path baseDirectory;
    private final HeadersDetector headersDetector;
    private final RangeReader rangeReader;
    private final ETagService eTagService;
    private final ContentCompressor contentCompressor;
    private final ConcurrentHashMap<Path, ReentrantReadWriteLock> fileLocks = new ConcurrentHashMap<>();

    /**
     * Strategy / Dependency Inversion abstraction for reading byte ranges from a
     * file path.
     * Defined on Handlers alongside ETagService and
     * ContentCompressor
     * so RangeRequestHandler can implement it without circular inheritance.
     */
    @FunctionalInterface
    public interface RangeReader {
        byte[] readRange(Path filePath, ByteRange range) throws IOException;
    }

    /**
     * Dependency Inversion abstraction liberating handlers from
     * ETagManager.getInstance()
     */
    public interface ETagService {
        String generate(Path filePath) throws IOException;

        boolean matches(Path filePath, String candidateETag) throws IOException;

        Optional<String> getCached(Path filePath);
    }

    /**
     * Strategy / Dependency Inversion abstraction freeing up handlers from static
     * GZipCompressor.
     */
    public interface ContentCompressor {
        String encoding();

        byte[] compress(byte[] content) throws IOException;
    }

    /**
     * Default constructor preserving compatibility with Main and ClientHandlerTest
     * 
     */
    public Handlers() {
        this(
                null,
                HeadersDetector.DEFAULT,
                new RangeRequestHandler(),
                new ETagManagerAdapter(ETagManager.getInstance()),
                new GzipCompressorAdapter());
    }

    /** Serves files inside the chosen folder using the production collaborators. */
    public Handlers(Path baseDirectory) {
        this(Objects.requireNonNull(baseDirectory, "baseDirectory"), HeadersDetector.DEFAULT,
                new RangeRequestHandler(), new ETagManagerAdapter(ETagManager.getInstance()),
                new GzipCompressorAdapter());
    }

    /**
     * Constructor Injection entry point for production sandboxing
     * ({@code baseDirectory}) and
     * unit testing with fake/mock collaborators.
     */
    public Handlers(
            Path baseDirectory,
            HeadersDetector headersDetector,
            RangeReader rangeReader,
            ETagService eTagService,
            ContentCompressor contentCompressor) {
        this.baseDirectory = baseDirectory == null ? null : baseDirectory.toAbsolutePath().normalize();
        this.headersDetector = Objects.requireNonNull(headersDetector, "headersDetector");
        this.rangeReader = Objects.requireNonNull(rangeReader, "rangeReader");
        this.eTagService = Objects.requireNonNull(eTagService, "eTagService");
        this.contentCompressor = Objects.requireNonNull(contentCompressor, "contentCompressor");
    }

    public HttpResponse createFileHandler(String fileName) {
        Optional<Path> resolved = resolveValidatedPath(fileName);
        if (resolved.isEmpty()) {
            return badRequest("File name is missing");
        }
        Path filePath = resolved.get();

        // Changed: Acquire write lock only for this specific path instead of
        // synchronizing all handlers.
        Lock writeLock = lockFor(filePath).writeLock();
        writeLock.lock();
        try {
            if (filePath.getParent() != null && !Files.exists(filePath.getParent())) {
                return HttpResponse.builder(HttpStatus.INTERNAL_SERVER_ERROR).text("Failed to Create File").build();
            }
            // Changed: Use NIO Files.createFile for atomic creation instead of legacy
            // File.createNewFile.
            Files.createFile(filePath);
            return HttpResponse.builder(HttpStatus.CREATED)
                    .header("ETag", eTagService.generate(filePath))
                    .text("File Created")
                    .build();
        } catch (FileAlreadyExistsException e) {
            var conflict = HttpResponse.builder(HttpStatus.CONFLICT).text("File Already Exists");
            eTagService.getCached(filePath).ifPresent(tag -> conflict.header("ETag", tag));
            return conflict.build();
        } catch (IOException e) {
            return HttpResponse.builder(HttpStatus.INTERNAL_SERVER_ERROR).text("Failed to Create File").build();
        } finally {
            writeLock.unlock();
        }
    }

    public HttpResponse getFileHandler(HttpRequest request, String fileName) throws IOException {
        Objects.requireNonNull(request, "request");
        Optional<Path> resolved = resolveValidatedPath(fileName);
        if (resolved.isEmpty()) {
            return badRequest("File name is missing");
        }
        Path filePath = resolved.get();

        // Changed: Use per-file read lock so concurrent GET requests can happen in
        // parallel.
        Lock readLock = lockFor(filePath).readLock();
        readLock.lock();
        try {
            if (!Files.isRegularFile(filePath)) {
                return HttpResponse.builder(HttpStatus.NOT_FOUND).text("File Not Found").build();
            }

            HttpHeaders headers = request.headers();
            Optional<HttpResponse> notModified = tryBuildNotModifiedResponse(filePath, headers);
            if (notModified.isPresent()) {
                return notModified.get();
            }

            Optional<FilePayload> payload = readFilePayload(filePath, headers);
            if (payload.isEmpty()) {
                return HttpResponse.builder(HttpStatus.INTERNAL_SERVER_ERROR).text("Failed to read file").build();
            }

            return buildFileResponse(filePath, headers, payload.get());
        } finally {
            readLock.unlock();
        }
    }

    public HttpResponse updateFileHandler(HttpRequest request, String fileName) {
        Objects.requireNonNull(request, "request");
        Optional<Path> resolved = resolveValidatedPath(fileName);
        if (resolved.isEmpty()) {
            return badRequest("File name is missing");
        }
        if (request.body().length() == 0) {
            return badRequest("Content to be added is missing");
        }
        Path filePath = resolved.get();

        // Changed: Per-file write lock (same logic as per file read)).
        Lock writeLock = lockFor(filePath).writeLock();
        writeLock.lock();
        try {
            if (!Files.isRegularFile(filePath)) {
                return HttpResponse.builder(HttpStatus.NOT_FOUND).text("File Not Found").build();
            }
            Files.writeString(
                    filePath,
                    "\n" + request.body().asText(StandardCharsets.UTF_8),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.APPEND);
            return HttpResponse.builder(HttpStatus.OK)
                    .header("ETag", eTagService.generate(filePath))
                    .text("Content added successfully")
                    .build();
        } catch (IOException e) {
            return HttpResponse.builder(HttpStatus.INTERNAL_SERVER_ERROR).text("Internal Server Error").build();
        } finally {
            writeLock.unlock();
        }
    }

    public HttpResponse pingHandler(HttpRequest request) {
        return HttpResponse.builder(HttpStatus.OK).text("Pong").build();
    }

    /**
     * Changed: Extracted duplicated fileName validation across create/get/update
     * (DRY) and added
     * null as well as path checks.
     */
    private Optional<Path> resolveValidatedPath(String rawFileName) {
        if (rawFileName == null) {
            return Optional.empty();
        }
        String trimmed = rawFileName.trim();
        if (trimmed.isEmpty() || trimmed.indexOf('\0') >= 0) {
            return Optional.empty();
        }
        try {
            Path candidate = Path.of(trimmed);
            for (Path segment : candidate) {
                if ("..".equals(segment.toString())) {
                    return Optional.empty();
                }
            }
            Path normalized = baseDirectory != null
                    ? baseDirectory.resolve(candidate).normalize()
                    : candidate.toAbsolutePath().normalize();
            if (baseDirectory != null && !normalized.startsWith(baseDirectory)) {
                return Optional.empty();
            }
            return Optional.of(normalized);
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    /**
     * Changed: Extracted conditional-GET step from getFileHandler and guarded
     * against null
     * ETag header values.
     */
    private Optional<HttpResponse> tryBuildNotModifiedResponse(Path filePath, HttpHeaders headers) throws IOException {
        Optional<String> ifNoneMatch = headersDetector.extractIfNoneMatch(headers);
        if (ifNoneMatch.isEmpty() || !eTagService.matches(filePath, ifNoneMatch.get())) {
            return Optional.empty();
        }
        var response = HttpResponse.builder(HttpStatus.NOT_MODIFIED);
        eTagService.getCached(filePath).ifPresent(tag -> response.header("ETag", tag));
        return Optional.of(response.build());
    }

    /**
     * Changed: Extracted range vs. full-file reading into a focused helper using
     * ByteRange
     * instead of the 0, 0 sentinel, so bytes=0-0 is properly served as 206.
     */
    private Optional<FilePayload> readFilePayload(Path filePath, HttpHeaders headers) throws IOException {
        long fileSize = Files.size(filePath);
        Optional<ByteRange> requestedRange = headersDetector.extractRange(headers, fileSize);
        if (requestedRange.isPresent()) {
            ByteRange range = requestedRange.get();
            try {
                byte[] slice = rangeReader.readRange(filePath, range);
                return Optional.of(new FilePayload(slice, range.toContentRangeHeader(fileSize)));
            } catch (IllegalArgumentException e) {
                // Fall back to full file only if range bounds became stale before reading.
            }
        }
        try {
            return Optional.of(new FilePayload(Files.readAllBytes(filePath), null));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /**
     * Changed: Extracted response decoration (status, Content-Range or
     * Content-Encoding, and ETag)
     * from getFileHandler for Single Responsibility and readability.
     */
    private HttpResponse buildFileResponse(Path filePath, HttpHeaders headers, FilePayload payload) throws IOException {
        byte[] body = payload.bytes();
        var response = HttpResponse.builder(
                payload.isPartial() ? HttpStatus.PARTIAL_CONTENT : HttpStatus.OK);

        if (payload.isPartial()) {
            response.header("Content-Range", payload.contentRange());
        } else if (headersDetector.supportsGzipEncoding(headers)) {
            try {
                body = contentCompressor.compress(body);
                response.header("Content-Encoding", contentCompressor.encoding());
            } catch (IOException e) {
                return HttpResponse.builder(HttpStatus.INTERNAL_SERVER_ERROR)
                        .text("Failed to compress file")
                        .build();
            }
        }

        return response.header("ETag", eTagService.generate(filePath))
                .body(body)
                .build();
    }

    private ReentrantReadWriteLock lockFor(Path normalizedPath) {
        return fileLocks.computeIfAbsent(normalizedPath, ignored -> new ReentrantReadWriteLock());
    }

    private static HttpResponse badRequest(String message) {
        return HttpResponse.builder(HttpStatus.BAD_REQUEST).text(message).build();
    }

    private record FilePayload(byte[] bytes, String contentRange) {
        boolean isPartial() {
            return contentRange != null;
        }
    }

    /**
     * Adapter Pattern: Bridges ETagManager singleton to ETagService
     * without modifying ETagManager.java.
     */
    private static final class ETagManagerAdapter implements ETagService {
        private final ETagManager delegate;

        private ETagManagerAdapter(ETagManager delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        @Override
        public String generate(Path filePath) throws IOException {
            return delegate.generateETag(filePath.toString());
        }

        @Override
        public boolean matches(Path filePath, String candidateETag) throws IOException {
            return delegate.compare(filePath.toString(), candidateETag);
        }

        @Override
        public Optional<String> getCached(Path filePath) {
            return Optional.ofNullable(delegate.getFileEtag(filePath.toString()));
        }
    }

    /**
     * Adapter Pattern: Bridges static GZipCompressor#compressFile(byte[]) to
     * ContentCompressor without modifying GZipCompressor.java.
     */
    private static final class GzipCompressorAdapter implements ContentCompressor {
        @Override
        public String encoding() {
            return "gzip";
        }

        @Override
        public byte[] compress(byte[] content) throws IOException {
            return GZipCompressor.compressFile(content);
        }
    }
}
