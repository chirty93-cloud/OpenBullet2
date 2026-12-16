package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;
import java.util.zip.ZipException;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GZipTest {
    @Test
    void readsDotNetGzipStream() throws IOException {
        // Generated with RuriLib.Helpers.GZip.Zip on .NET 10.
        byte[] compressed = Base64.getDecoder().decode("H4sIAAAAAAAAA4tKPLrn8OajTUfaFT7M7+kFAPEoT24PAAAA");
        byte[] original = "Zażółć 🌍".getBytes(UTF_8);
        assertArrayEquals(original, GZip.unzip(compressed, original.length));
    }

    @Test
    void acceptsBothEmptyRepresentations() throws IOException {
        byte[] compressed = GZip.zip(new byte[0]);
        assertTrue(compressed.length > 0);
        assertArrayEquals(new byte[0], GZip.unzip(compressed, 0));
        assertArrayEquals(new byte[0], GZip.unzip(new byte[0], 0));
        assertThrows(IllegalArgumentException.class, () -> GZip.unzip(new byte[0], -1));
    }

    @Test
    void roundTripsMultipleBuffers() throws IOException {
        byte[] original = new byte[65537];
        new Random(27).nextBytes(original);
        assertArrayEquals(original, GZip.unzip(GZip.zip(original), original.length + 1));
    }

    @Test
    void rejectsOversizedOutputInsteadOfTruncatingIt() throws IOException {
        byte[] compressed = GZip.zip(new byte[1_000_000]);
        assertThrows(IOException.class, () -> GZip.unzip(compressed, 0));
        assertThrows(IOException.class, () -> GZip.unzip(compressed, 1024));
    }

    @Test
    void appliesOneLimitAcrossConcatenatedMembers() throws IOException {
        byte[] first = GZip.zip(new byte[]{1, 2});
        byte[] second = GZip.zip(new byte[]{3});
        byte[] combined = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, combined, first.length, second.length);
        assertArrayEquals(new byte[]{1, 2, 3}, GZip.unzip(combined, 3));
        assertThrows(IOException.class, () -> GZip.unzip(combined, 2));
    }

    @Test
    void verifiesHeaderAndTrailerEvenWhenDataExactlyFits() throws IOException {
        assertThrows(ZipException.class, () -> GZip.unzip(new byte[]{1, 2, 3}, 10));
        byte[] compressed = GZip.zip(new byte[]{1, 2, 3});
        byte[] truncated = Arrays.copyOf(compressed, compressed.length - 1);
        assertThrows(IOException.class, () -> GZip.unzip(truncated, 3));
        compressed[compressed.length - 8] ^= 1;
        assertThrows(ZipException.class, () -> GZip.unzip(compressed, 3));
    }
}
