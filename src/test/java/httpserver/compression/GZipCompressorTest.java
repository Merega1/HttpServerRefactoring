package httpserver.compression;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GZipCompressorTest {
    @Test
    void compressesAndDecompressesTextBinaryAndEmptyArrays() throws IOException {
        var compressor = new GZipCompressor();
        assertEquals("gzip", compressor.encoding());
        assertEquals(GZipCompressor.DEFAULT_BUFFER_SIZE, compressor.bufferSize());

        byte[] text = "Hello, HTTP Server Compression!".repeat(20).getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(text, gunzip(compressor.compress(text)));

        byte[] binary = {0x00, 0x01, (byte) 0xFF, 0x7F, (byte) 0x80, 0x0A};
        assertArrayEquals(binary, gunzip(compressor.compress(binary)));

        byte[] empty = new byte[0];
        assertArrayEquals(empty, gunzip(compressor.compress(empty)));

        assertArrayEquals(text, gunzip(GZipCompressor.compressFile(text)));
    }

    @Test
    void streamsMultiChunkPayloadWithoutClosingCallerStreams() throws IOException {
        byte[] payload = new byte[20_000];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i * 31);
        }

        var closeTrackingIn = new CloseTrackingInputStream(new ByteArrayInputStream(payload));
        var rawOut = new ByteArrayOutputStream();
        var closeTrackingOut = new CloseTrackingOutputStream(rawOut);

        var compressor = new GZipCompressor(64);
        assertEquals(64, compressor.bufferSize());
        compressor.compress(closeTrackingIn, closeTrackingOut);

        assertFalse(closeTrackingIn.closed);
        assertFalse(closeTrackingOut.closed);
        assertArrayEquals(payload, gunzip(rawOut.toByteArray()));
    }

    @Test
    void validatesNullInputsAndNonPositiveBufferSize() {
        var compressor = new GZipCompressor();
        assertThrows(IllegalArgumentException.class, () -> new GZipCompressor(0));
        assertThrows(IllegalArgumentException.class, () -> new GZipCompressor(-16));
        assertThrows(NullPointerException.class, () -> compressor.compress(null));
        assertThrows(NullPointerException.class, () -> GZipCompressor.compressFile(null));
        assertThrows(NullPointerException.class,
                () -> compressor.compress(null, new ByteArrayOutputStream()));
        assertThrows(NullPointerException.class,
                () -> compressor.compress(new ByteArrayInputStream(new byte[0]), null));
    }

    private static byte[] gunzip(byte[] compressed) throws IOException {
        try (var gis = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            return gis.readAllBytes();
        }
    }

    private static final class CloseTrackingInputStream extends FilterInputStream {
        boolean closed;

        CloseTrackingInputStream(ByteArrayInputStream in) {
            super(in);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }

    private static final class CloseTrackingOutputStream extends FilterOutputStream {
        boolean closed;

        CloseTrackingOutputStream(ByteArrayOutputStream out) {
            super(out);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
