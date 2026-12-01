package httpserver.http;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

public final class HttpBody {
    private static final HttpBody EMPTY = new HttpBody(new byte[0]);

    private final byte[] bytes;

    private HttpBody(byte[] bytes) {
        this.bytes = bytes;
    }

    public static HttpBody empty() {
        return EMPTY;
    }

    public static HttpBody of(byte[] bytes) {
        return new HttpBody(bytes.clone());
    }

    public static HttpBody utf8(String text) {
        return new HttpBody(text.getBytes(StandardCharsets.UTF_8));
    }

    public int length() {
        return bytes.length;
    }

    public byte[] bytes() {
        return bytes.clone();
    }

    public String asText(Charset charset) {
        return new String(bytes, Objects.requireNonNull(charset));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof HttpBody body && Arrays.equals(bytes, body.bytes);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }
}
