package httpserver.files;

import httpserver.http.HeadersDetector.ByteRange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RangeRequestHandlerTest {
    @Test
    void readsSingleByteMiddleSliceLastByteAndFullFile(@TempDir Path dir) throws IOException {
        byte[] content = "0123456789".getBytes(StandardCharsets.US_ASCII);
        Path file = Files.write(dir.resolve("digits.txt"), content);
        var reader = new RangeRequestHandler();

        assertArrayEquals(new byte[]{'0'}, reader.readRange(file, new ByteRange(0, 0)));
        assertArrayEquals("345".getBytes(StandardCharsets.US_ASCII), reader.readRange(file, new ByteRange(3, 5)));
        assertArrayEquals(new byte[]{'9'}, reader.readRange(file, new ByteRange(9, 9)));
        assertArrayEquals(content, reader.readRange(file, new ByteRange(0, 9)));
        assertArrayEquals("234".getBytes(StandardCharsets.US_ASCII),
                reader.handleRangeRequest(file.toString(), 2, 4));
    }

    @Test
    void preservesArbitraryBinaryBytesInRange(@TempDir Path dir) throws IOException {
        byte[] binary = {0x00, 0x10, (byte) 0xFF, 0x7F, (byte) 0x80};
        Path file = Files.write(dir.resolve("bin.dat"), binary);

        assertArrayEquals(new byte[]{(byte) 0xFF, 0x7F},
                new RangeRequestHandler().readRange(file, new ByteRange(2, 3)));
    }

    @Test
    void rejectsOutOfBoundsEndIncludingOffByOneAtFileLength(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("small.txt"), "abc");
        var reader = new RangeRequestHandler();

        assertThrows(IllegalArgumentException.class, () -> reader.readRange(file, new ByteRange(0, 3)));
        assertThrows(IllegalArgumentException.class, () -> reader.handleRangeRequest(file.toString(), 1, 3));
    }

    @Test
    void rejectsEmptyFileMissingFileDirectoryAndChunkLimitExceeded(@TempDir Path dir) throws IOException {
        Path empty = Files.write(dir.resolve("empty.txt"), new byte[0]);
        Path tenBytes = Files.write(dir.resolve("ten.txt"), new byte[10]);
        Path missing = dir.resolve("missing.txt");

        var smallLimitReader = new RangeRequestHandler(4);

        assertThrows(IllegalArgumentException.class, () -> smallLimitReader.readRange(empty, new ByteRange(0, 0)));
        assertThrows(IllegalArgumentException.class, () -> smallLimitReader.readRange(missing, new ByteRange(0, 0)));
        assertThrows(IllegalArgumentException.class, () -> smallLimitReader.readRange(dir, new ByteRange(0, 0)));
        assertThrows(IllegalArgumentException.class, () -> smallLimitReader.readRange(tenBytes, new ByteRange(0, 4)));
        assertThrows(IllegalArgumentException.class, () -> new RangeRequestHandler(0));
        assertThrows(NullPointerException.class, () -> smallLimitReader.readRange(null, new ByteRange(0, 0)));
        assertThrows(NullPointerException.class, () -> smallLimitReader.readRange(tenBytes, null));
    }
}
