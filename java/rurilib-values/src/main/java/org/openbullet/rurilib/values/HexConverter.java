package org.openbullet.rurilib.values;

import java.util.HexFormat;

/** Hexadecimal byte strings with optional spaces and lowercase 0x prefixes. */
public final class HexConverter {
    private HexConverter() {}

    public static String toHexString(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }

    public static byte[] toByteArray(String text) {
        return toByteArray(text, true);
    }

    public static byte[] toByteArray(String text, boolean addPadding) {
        String digits = text.replace(" ", "").replace("0x", "");
        if (addPadding) {
            digits = StringExtensions.padLeftToNearestMultiple(digits, 2);
        }
        return HexFormat.of().parseHex(digits);
    }
}
