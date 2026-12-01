package httpserver;

import httpserver.http.HttpRequest;
import httpserver.http.HttpResponse;
import httpserver.http.HttpStatus;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class Handlers {
    public synchronized HttpResponse createFileHandler(String fileName) {
        fileName = fileName.trim();
        if (fileName.isEmpty()) {
            return HttpResponse.builder(HttpStatus.BAD_REQUEST).text("File name is missing").build();
        }

        var etags = ETagManager.getInstance();
        try {
            if (new File(fileName).createNewFile()) {
                return HttpResponse.builder(HttpStatus.CREATED)
                        .header("ETag", etags.generateETag(fileName))
                        .text("File Created")
                        .build();
            }

            var conflict = HttpResponse.builder(HttpStatus.CONFLICT).text("File Already Exists");
            String cachedTag = etags.getFileEtag(fileName);
            if (cachedTag != null) {
                conflict.header("ETag", cachedTag);
            }
            return conflict.build();
        } catch (IOException e) {
            return HttpResponse.builder(HttpStatus.INTERNAL_SERVER_ERROR).text("Failed to Create File").build();
        }
    }

    public synchronized HttpResponse getFileHandler(HttpRequest request, String fileName) throws IOException {
        fileName = fileName.trim();
        if (fileName.isEmpty()) {
            return HttpResponse.builder(HttpStatus.BAD_REQUEST).text("File name is missing").build();
        }

        File file = new File(fileName);
        if (!file.exists()) {
            return HttpResponse.builder(HttpStatus.NOT_FOUND).text("File Not Found").build();
        }

        var etags = ETagManager.getInstance();
        var detector = new HeadersDetector();
        var headers = request.headers();
        if (detector.detectIfNoneMatch(headers)
                && etags.compare(fileName, headers.firstValue("If-None-Match").orElseThrow().trim())) {
            return HttpResponse.builder(HttpStatus.NOT_MODIFIED)
                    .header("ETag", etags.getFileEtag(fileName))
                    .build();
        }

        byte[] fileContent = null;
        String contentRange = null;
        if (detector.detectRange(headers)) {
            long[] range = Utilities.parseRange(headers.firstValue("Range").orElseThrow(), file.length());
            long start = range[0];
            long end = range[1];
            if (start != 0 || end != 0) {
                try {
                    fileContent = new RangeRequestHandler().handleRangeRequest(fileName, start, end);
                    contentRange = "bytes " + start + "-" + end + "/" + file.length();
                } catch (IOException e) {
                    // Fall back to the full file when the partial read fails.
                }
            }
        }

        if (fileContent == null) {
            try (var input = new FileInputStream(file)) {
                fileContent = input.readAllBytes();
            } catch (IOException e) {
                return HttpResponse.builder(HttpStatus.INTERNAL_SERVER_ERROR).text("Failed to read file").build();
            }
        }

        var response = HttpResponse.builder(contentRange == null ? HttpStatus.OK : HttpStatus.PARTIAL_CONTENT);
        if (contentRange != null) {
            response.header("Content-Range", contentRange);
        } else if (detector.detectAcceptEncoding(headers)) {
            try {
                fileContent = GZipCompressor.compressFile(fileContent);
                response.header("Content-Encoding", "gzip");
            } catch (IOException e) {
                return HttpResponse.builder(HttpStatus.INTERNAL_SERVER_ERROR).text("Failed to compress file").build();
            }
        }

        return response.header("ETag", etags.generateETag(fileName)).body(fileContent).build();
    }

    public synchronized HttpResponse updateFileHandler(HttpRequest request, String fileName) {
        fileName = fileName.trim();
        if (fileName.isEmpty()) {
            return HttpResponse.builder(HttpStatus.BAD_REQUEST).text("File name is missing").build();
        }
        if (request.body().length() == 0) {
            return HttpResponse.builder(HttpStatus.BAD_REQUEST).text("Content to be added is missing").build();
        }
        if (!new File(fileName).exists()) {
            return HttpResponse.builder(HttpStatus.NOT_FOUND).text("File Not Found").build();
        }

        try {
            try (var writer = new FileWriter(fileName, StandardCharsets.UTF_8, true)) {
                writer.write("\n");
                writer.write(request.body().asText(StandardCharsets.UTF_8));
            }
            return HttpResponse.builder(HttpStatus.OK)
                    .header("ETag", ETagManager.getInstance().generateETag(fileName))
                    .text("Content added successfully")
                    .build();
        } catch (IOException e) {
            return HttpResponse.builder(HttpStatus.INTERNAL_SERVER_ERROR).text("Internal Server Error").build();
        }
    }

    public synchronized HttpResponse pingHandler(HttpRequest request) {
        return HttpResponse.builder(HttpStatus.OK).text("Pong").build();
    }
}
