package httpserver.http;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpMessagesTest {
    @Test
    void parserCountsBodyBytesAndPreservesTheNextRequest() throws IOException {
        String messages = "UPDATE /update/demo.txt HTTP/1.1\r\nHost: localhost\r\ncontent-length: 2\r\n\r\né"
                + "GET /file/demo.txt HTTP/1.1\r\nHost: localhost\r\n\r\n";
        var input = new ByteArrayInputStream(messages.getBytes(StandardCharsets.UTF_8));
        var parser = new HttpRequestParser();

        HttpRequest first = parser.parse(input).orElseThrow();
        assertEquals(HttpMethod.UPDATE, first.method());
        assertEquals("/update/demo.txt", first.target());
        assertEquals("HTTP/1.1", first.version());
        assertEquals("é", first.body().asText(StandardCharsets.UTF_8));

        HttpRequest second = parser.parse(input).orElseThrow();
        assertEquals("/file/demo.txt", second.target());
        assertEquals(0, second.body().length());
        assertTrue(parser.parse(input).isEmpty());
    }

    @Test
    void parserReportsAnIncompleteBodyAndAnUnsupportedMethod() {
        var parser = new HttpRequestParser();
        var incomplete = new ByteArrayInputStream(
                "POST /create/demo.txt HTTP/1.1\r\nHost: localhost\r\nContent-Length: 2\r\n\r\na"
                        .getBytes(StandardCharsets.US_ASCII));
        var unsupported = new ByteArrayInputStream(
                "OPTIONS /file/demo.txt HTTP/1.1\r\nHost: localhost\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));

        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(HttpParseException.class, () -> parser.parse(incomplete)).status());
        assertEquals(HttpStatus.NOT_IMPLEMENTED,
                assertThrows(HttpParseException.class, () -> parser.parse(unsupported)).status());
    }

    @Test
    void responseBuilderMakesAnImmutableSnapshot() {
        byte[] source = {1, 2};
        var builder = HttpResponse.builder(HttpStatus.OK).header("X-Example", "first").body(source);
        source[0] = 9;
        HttpResponse response = builder.build();
        builder.header("x-example", "second");
        response.body().bytes()[1] = 9;

        assertEquals(List.of("first"), response.headers().values("X-EXAMPLE"));
        assertArrayEquals(new byte[]{1, 2}, response.body().bytes());
        assertThrows(IllegalArgumentException.class, () -> builder.header("Invalid Name", "value"));
    }

    @Test
    void writerPreservesBinaryBytesAndUsesTheirLength() throws IOException {
        byte[] bytes = {0, (byte) 0xff, 10};
        var response = HttpResponse.builder(HttpStatus.OK).body(bytes).build();
        var output = new ByteArrayOutputStream();

        new HttpResponseWriter().write(response, output);

        byte[] wire = output.toByteArray();
        int bodyOffset = "HTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\n".length();
        assertEquals("HTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\n",
                new String(wire, 0, bodyOffset, StandardCharsets.US_ASCII));
        assertArrayEquals(bytes, Arrays.copyOfRange(wire, bodyOffset, wire.length));
    }

    @Test
    void writerFramesTextByItsUtf8ByteCount() throws IOException {
        var output = new ByteArrayOutputStream();
        var response = HttpResponse.builder(HttpStatus.OK).text("été").build();

        new HttpResponseWriter().write(response, output);

        assertEquals("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nété",
                output.toString(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class,
                () -> HttpResponse.builder(HttpStatus.OK).header("Content-Length", "3").text("été").build());
    }

    @Test
    void notModifiedEndsAtTheHeaderBoundary() throws IOException {
        var output = new ByteArrayOutputStream();
        var response = HttpResponse.builder(HttpStatus.NOT_MODIFIED).header("ETag", "\"abc\"").build();

        new HttpResponseWriter().write(response, output);

        assertEquals("HTTP/1.1 304 Not Modified\r\netag: \"abc\"\r\n\r\n",
                output.toString(StandardCharsets.US_ASCII));
        assertThrows(IllegalArgumentException.class,
                () -> HttpResponse.builder(HttpStatus.NOT_MODIFIED).text("body").build());
    }
}
