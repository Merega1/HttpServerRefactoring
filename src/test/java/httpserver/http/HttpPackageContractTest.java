package httpserver.http;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpPackageContractTest {
    @Test
    void headersPreserveRepeatedValuesAndFreezeASnapshot() {
        var builder = HttpHeaders.builder().add("X-Tag", "one").add("x-tag", "two");
        var headers = builder.build();

        builder.add("X-TAG", "three");

        assertEquals(List.of("one", "two"), headers.values("x-TAG"));
        assertEquals(Optional.of("one"), headers.firstValue("X-Tag"));
        assertThrows(UnsupportedOperationException.class, () -> headers.values("X-Tag").add("four"));
        assertThrows(UnsupportedOperationException.class, () -> headers.asMap().clear());
    }

    @Test
    void emptyHeaderValueIsDifferentFromAnAbsentHeader() {
        var headers = HttpHeaders.builder().add("X-Flag", "").build();

        assertEquals(Optional.of(""), headers.firstValue("X-Flag"));
        assertEquals(Optional.empty(), headers.firstValue("X-Missing"));
        assertTrue(HttpHeaders.empty().asMap().isEmpty());
    }

    @Test
    void headersRejectInvalidNamesAndValues() {
        var builder = HttpHeaders.builder();

        assertThrows(IllegalArgumentException.class, () -> builder.add("", "value"));
        assertThrows(IllegalArgumentException.class, () -> builder.add("X Tag", "value"));
        assertThrows(IllegalArgumentException.class, () -> builder.add("X-Tag", "a\0b"));
    }

    @Test
    void bodyCopiesBytesAndUsesContentEquality() {
        byte[] input = {0, (byte) 0xff};
        var body = HttpBody.of(input);

        input[0] = 7;
        body.bytes()[1] = 7;

        assertArrayEquals(new byte[]{0, (byte) 0xff}, body.bytes());
        var equalBody = HttpBody.of(new byte[]{0, (byte) 0xff});
        assertEquals(equalBody, body);
        assertEquals(equalBody.hashCode(), body.hashCode());
        assertEquals(0, HttpBody.empty().length());
    }

    @Test
    void requestBuilderProvidesEmptyDefaultsAndValidatesTheRequestLine() {
        var request = HttpRequest.builder(HttpMethod.GET, "/file/demo.txt?download=1", "HTTP/1.1").build();

        assertEquals("/file/demo.txt?download=1", request.target());
        assertTrue(request.headers().asMap().isEmpty());
        assertEquals(0, request.body().length());
        assertThrows(IllegalArgumentException.class,
                () -> HttpRequest.builder(HttpMethod.GET, "file/demo.txt", "HTTP/1.1").build());
        assertThrows(IllegalArgumentException.class,
                () -> HttpRequest.builder(HttpMethod.GET, "/file/demo.txt", "invalid").build());
    }

    @Test
    void parserEnforcesTheConfiguredBodyLimitInBytes() throws IOException {
        String request = "UPDATE /update/demo.txt HTTP/1.1\r\nHost: localhost\r\n"
                + "Content-Length: 4\r\n\r\nabcd";

        assertEquals(4, new HttpRequestParser(4).parse(input(request)).orElseThrow().body().length());
        var error = assertThrows(HttpParseException.class,
                () -> new HttpRequestParser(3).parse(input(request)));
        assertEquals(HttpStatus.CONTENT_TOO_LARGE, error.status());
    }

    @Test
    void parserDistinguishesMissingHostFromUnsupportedVersion() {
        var parser = new HttpRequestParser();

        var missingHost = assertThrows(HttpParseException.class,
                () -> parser.parse(input("GET /file/demo.txt HTTP/1.1\r\n\r\n")));
        var unsupportedVersion = assertThrows(HttpParseException.class,
                () -> parser.parse(input("GET /file/demo.txt HTTP/1.0\r\nHost: localhost\r\n\r\n")));

        assertEquals(HttpStatus.BAD_REQUEST, missingHost.status());
        assertEquals(HttpStatus.HTTP_VERSION_NOT_SUPPORTED, unsupportedVersion.status());
    }

    @ParameterizedTest
    @CsvSource({
            "Expect: 100-continue, EXPECTATION_FAILED",
            "Transfer-Encoding: chunked, NOT_IMPLEMENTED"
    })
    void parserReportsUnsupportedRequestHeaders(String header, HttpStatus expectedStatus) {
        var parser = new HttpRequestParser();
        String request = "POST /file/demo.txt HTTP/1.1\r\nHost: localhost\r\n" + header + "\r\n\r\n";

        var error = assertThrows(HttpParseException.class, () -> parser.parse(input(request)));

        assertEquals(expectedStatus, error.status());
    }

    @Test
    void parserReportsConflictingBodyFramingAsBadRequest() {
        var parser = new HttpRequestParser();
        String request = "POST /file/demo.txt HTTP/1.1\r\nHost: localhost\r\n"
                + "Content-Length: 0\r\nTransfer-Encoding: chunked\r\n\r\n";

        var error = assertThrows(HttpParseException.class, () -> parser.parse(input(request)));

        assertEquals(HttpStatus.BAD_REQUEST, error.status());
    }

    @Test
    void writerSendsRepeatedFieldsAndFramesAnEmptyBody() throws IOException {
        var response = HttpResponse.builder(HttpStatus.OK)
                .header("X-Tag", "one")
                .header("x-tag", "two")
                .build();
        var output = new ByteArrayOutputStream();

        new HttpResponseWriter().write(response, output, true);

        assertEquals("HTTP/1.1 200 OK\r\nx-tag: one\r\nx-tag: two\r\n"
                + "Connection: close\r\nContent-Length: 0\r\n\r\n", output.toString(StandardCharsets.US_ASCII));
    }

    private static ByteArrayInputStream input(String message) {
        return new ByteArrayInputStream(message.getBytes(StandardCharsets.US_ASCII));
    }
}
