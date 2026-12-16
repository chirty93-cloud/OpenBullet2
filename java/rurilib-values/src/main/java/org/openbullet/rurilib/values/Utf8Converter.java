package org.openbullet.rurilib.values;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** UTF-8 conversion with the replacement behavior of .NET Encoding.UTF8. */
public final class Utf8Converter {
    private static final Pattern UNPAIRED_SURROGATE = Pattern.compile("\\p{Cs}");

    private Utf8Converter() {}

    public static byte[] toByteArray(String text) {
        // String.getBytes would substitute '?' for an unpaired UTF-16 surrogate.
        return UNPAIRED_SURROGATE.matcher(text).replaceAll("\uFFFD").getBytes(StandardCharsets.UTF_8);
    }

    public static String fromByteArray(byte[] bytes) {
        // ED A0..BF would encode a surrogate. .NET replaces each invalid byte
        // separately, whereas the JDK groups the sequence into one replacement.
        byte[] input = bytes;
        for (int i = 0; i + 1 < bytes.length; i++) {
            if (bytes[i] == (byte) 0xed && (bytes[i + 1] & 0xe0) == 0xa0) {
                if (input == bytes) {
                    input = bytes.clone();
                }
                input[i] = (byte) 0xff;
            }
        }
        return new String(input, StandardCharsets.UTF_8);
    }
}
