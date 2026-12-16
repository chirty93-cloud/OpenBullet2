package org.openbullet.rurilib.values;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** In-memory GZip compression with a caller-supplied limit on expanded data. */
public final class GZip {
    private GZip() {}

    public static byte[] zip(byte[] bytes) throws IOException {
        var output = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(output)) {
            gzip.write(bytes);
        }
        return output.toByteArray();
    }

    /**
     * Reads at most maxOutputBytes across all members, accepting the empty .NET representation.
     * @throws IllegalArgumentException if the limit is negative
     * @throws IOException if the stream is corrupt or its expanded size exceeds the limit
     */
    public static byte[] unzip(byte[] bytes, int maxOutputBytes) throws IOException {
        if (maxOutputBytes < 0) {
            throw new IllegalArgumentException("maxOutputBytes must be non-negative");
        }
        if (bytes.length == 0) {
            return new byte[0];
        }
        try (var gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
            byte[] result = gzip.readNBytes(maxOutputBytes);
            // Reading past the boundary also checks the trailer for an exact fit.
            if (gzip.read() != -1) {
                throw new IOException("Decompressed data exceeds " + maxOutputBytes + " bytes");
            }
            return result;
        }
    }
}
