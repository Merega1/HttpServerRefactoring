package httpserver.http;

import httpserver.http.HeadersDetector.ByteRange;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeadersDetectorTest {
    private final HeadersDetector detector = new HeadersDetector();

    @Test
    void byteRangeValidatesInvariantsAndFormatsContentRange() {
        var single = new ByteRange(0, 0);
        assertEquals(1, single.length());
        assertEquals("bytes 0-0/10", single.toContentRangeHeader(10));

        var slice = new ByteRange(2, 5);
        assertEquals(4, slice.length());
        assertEquals("bytes 2-5/10", slice.toContentRangeHeader(10));

        assertThrows(IllegalArgumentException.class, () -> new ByteRange(-1, 5));
        assertThrows(IllegalArgumentException.class, () -> new ByteRange(5, 4));
    }

    @Test
    void detectsPersistentConnectionAcrossCaseAndTokenLists() {
        var exact = HttpHeaders.builder().add("Connection", "keep-alive").build();
        var mixedCaseAndTokens = HttpHeaders.builder().add("Connection", "upgrade, Keep-Alive").build();
        var close = HttpHeaders.builder().add("Connection", "close").build();

        assertTrue(detector.isPersistentConnection(exact));
        assertTrue(detector.isPersistentConnection(mixedCaseAndTokens));
        assertTrue(detector.isPersistantConnection(mixedCaseAndTokens));
        assertFalse(detector.isPersistentConnection(close));
        assertFalse(detector.isPersistentConnection(HttpHeaders.empty()));
        assertThrows(NullPointerException.class, () -> detector.isPersistentConnection(null));
    }

    @Test
    void extractsIfNoneMatchWithoutRejectingSingleCharEtags() {
        var singleChar = HttpHeaders.builder().add("If-None-Match", " a ").build();
        var blank = HttpHeaders.builder().add("If-None-Match", "   ").build();

        assertEquals(Optional.of("a"), detector.extractIfNoneMatch(singleChar));
        assertTrue(detector.detectIfNoneMatch(singleChar));

        assertEquals(Optional.empty(), detector.extractIfNoneMatch(blank));
        assertFalse(detector.detectIfNoneMatch(blank));
        assertEquals(Optional.empty(), detector.extractIfNoneMatch(HttpHeaders.empty()));
    }

    @Test
    void detectsGzipAcrossMultiValueAndQualityWeightedHeaders() {
        var exact = HttpHeaders.builder().add("Accept-Encoding", "gzip").build();
        var list = HttpHeaders.builder().add("Accept-Encoding", "deflate, GZIP;q=0.8, br").build();
        var disabled = HttpHeaders.builder().add("Accept-Encoding", "gzip;q=0, br").build();
        var invalidQ = HttpHeaders.builder().add("Accept-Encoding", "gzip;q=abc").build();
        var otherOnly = HttpHeaders.builder().add("Accept-Encoding", "br, deflate").build();

        assertTrue(detector.supportsGzipEncoding(exact));
        assertTrue(detector.supportsGzipEncoding(list));
        assertTrue(detector.detectAcceptEncoding(list));
        assertFalse(detector.supportsGzipEncoding(disabled));
        assertFalse(detector.supportsGzipEncoding(invalidQ));
        assertFalse(detector.supportsGzipEncoding(otherOnly));
        assertFalse(detector.supportsGzipEncoding(HttpHeaders.empty()));
    }

    @Test
    void extractsBoundedOpenEndedSuffixAndZeroByteRanges() {
        var zeroByte = HttpHeaders.builder().add("Range", "bytes=0-0").build();
        var bounded = HttpHeaders.builder().add("Range", "bytes=2-5").build();
        var clampedEnd = HttpHeaders.builder().add("Range", "bytes=2-999").build();
        var openEnded = HttpHeaders.builder().add("Range", "bytes=5-").build();
        var suffix = HttpHeaders.builder().add("Range", "bytes=-4").build();
        var oversizedSuffix = HttpHeaders.builder().add("Range", "bytes=-100").build();

        assertEquals(Optional.of(new ByteRange(0, 0)), detector.extractRange(zeroByte, 10));
        assertEquals(Optional.of(new ByteRange(2, 5)), detector.extractRange(bounded, 10));
        assertEquals(Optional.of(new ByteRange(2, 9)), detector.extractRange(clampedEnd, 10));
        assertEquals(Optional.of(new ByteRange(5, 9)), detector.extractRange(openEnded, 10));
        assertEquals(Optional.of(new ByteRange(6, 9)), detector.extractRange(suffix, 10));
        assertEquals(Optional.of(new ByteRange(0, 9)), detector.extractRange(oversizedSuffix, 10));
    }

    @Test
    void rejectsInvalidOrOutOfBoundsRanges() {
        var emptyBounds = HttpHeaders.builder().add("Range", "bytes=-").build();
        var wrongUnit = HttpHeaders.builder().add("Range", "items=0-5").build();
        var inverted = HttpHeaders.builder().add("Range", "bytes=8-3").build();
        var nonNumeric = HttpHeaders.builder().add("Range", "bytes=a-b").build();
        var zeroSuffix = HttpHeaders.builder().add("Range", "bytes=-0").build();
        var pastEnd = HttpHeaders.builder().add("Range", "bytes=10-12").build();

        assertFalse(detector.detectRange(emptyBounds));
        assertFalse(detector.detectRange(wrongUnit));
        assertFalse(detector.detectRange(nonNumeric));
        assertEquals(Optional.empty(), detector.extractRange(emptyBounds, 10));
        assertEquals(Optional.empty(), detector.extractRange(inverted, 10));
        assertEquals(Optional.empty(), detector.extractRange(zeroSuffix, 10));
        assertEquals(Optional.empty(), detector.extractRange(pastEnd, 10));
        assertEquals(Optional.empty(), detector.extractRange(
                HttpHeaders.builder().add("Range", "bytes=0-0").build(), 0));
    }
}
