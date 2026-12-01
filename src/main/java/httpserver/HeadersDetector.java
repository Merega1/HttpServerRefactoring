package httpserver;

import httpserver.http.HttpHeaders;

public class HeadersDetector {
    public boolean isPersistantConnection(HttpHeaders headers) {
        return headers.firstValue("Connection").filter("keep-alive"::equalsIgnoreCase).isPresent();
    }

    public boolean detectIfNoneMatch(HttpHeaders headers) {
        return headers.firstValue("If-None-Match").filter(value -> value.strip().length() > 1).isPresent();
    }

    public boolean detectAcceptEncoding(HttpHeaders headers) {
        return headers.firstValue("Accept-Encoding").filter("gzip"::equalsIgnoreCase).isPresent();
    }

    public boolean detectRange(HttpHeaders headers) {
        String range = headers.firstValue("Range").orElse("").strip();
        if (!range.startsWith("bytes=")) {
            return false;
        }
        String[] parts = range.substring(6).split("-");
        if (parts.length != 2) {
            return false;
        }
        try {
            if (!parts[0].isEmpty()) {
                Integer.parseInt(parts[0]);
            }
            if (!parts[1].isEmpty()) {
                Integer.parseInt(parts[1]);
            }
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
