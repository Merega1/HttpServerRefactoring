package httpserver.http;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

public final class HttpBody {
    private static final HttpBody EMPTY = new HttpBody(new byte[0]);

    private final byte[] bytes;

    /** Stores the byte array owned by this body. */
    private HttpBody(byte[] bytes) {
        this.bytes = bytes;
    }

    /** Returns the shared empty body. */
    public static HttpBody empty() {
        return EMPTY;
    }

    /** Creates a body from a defensive copy of the input bytes. */
    public static HttpBody of(byte[] bytes) {
        return new HttpBody(bytes.clone());
    }

    /** Encodes text as UTF-8 bytes and stores it in a body. */
    public static HttpBody utf8(String text) {
        return new HttpBody(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Returns the number of bytes in the body. */
    public int length() {
        return bytes.length;
    }

    /** Returns a copy of the body bytes. */
    public byte[] bytes() {
        return bytes.clone();
    }

    /** Decodes the body using the supplied character encoding. */
    public String asText(Charset charset) {
        return new String(bytes, Objects.requireNonNull(charset));
    }

    /** Compares two bodies by their byte contents. */
    @Override
    public boolean equals(Object other) {
        return other instanceof HttpBody body && Arrays.equals(bytes, body.bytes);
    }

    /** Computes a hash from the body bytes. */
    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }
}
