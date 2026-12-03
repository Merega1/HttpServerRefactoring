package httpserver.http;

public enum HttpStatus {
    OK(200, "OK"),
    CREATED(201, "Created"),
    PARTIAL_CONTENT(206, "Partial Content"),
    NOT_MODIFIED(304, "Not Modified"),
    BAD_REQUEST(400, "Bad Request"),
    NOT_FOUND(404, "Not Found"),
    CONFLICT(409, "Conflict"),
    CONTENT_TOO_LARGE(413, "Content Too Large"),
    EXPECTATION_FAILED(417, "Expectation Failed"),
    TOO_MANY_REQUESTS(429, "Too Many Requests"),
    INTERNAL_SERVER_ERROR(500, "Internal Server Error"),
    NOT_IMPLEMENTED(501, "Not Implemented"),
    HTTP_VERSION_NOT_SUPPORTED(505, "HTTP Version Not Supported");

    private final int code;
    private final String reasonPhrase;

    /** Pairs a numeric HTTP status with its reason phrase. */
    HttpStatus(int code, String reasonPhrase) {
        this.code = code;
        this.reasonPhrase = reasonPhrase;
    }

    /** Returns the numeric code used in the response status line. */
    public int code() {
        return code;
    }

    /** Returns the phrase written after the numeric status code. */
    public String reasonPhrase() {
        return reasonPhrase;
    }

    /** Checks whether this supported status permits a response body. */
    boolean allowsBody() {
        return this != NOT_MODIFIED;
    }
}
