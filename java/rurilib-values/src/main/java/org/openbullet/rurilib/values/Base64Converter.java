package org.openbullet.rurilib.values;

import java.util.Base64;

/** Standard Base64 and the unpadded URL variant used by RuriLib. */
public final class Base64Converter {
    private Base64Converter() {}

    public static String toBase64String(byte[] bytes) {
        return toBase64String(bytes, false);
    }

    public static String toBase64String(byte[] bytes, boolean urlEncoded) {
        return urlEncoded
                ? Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
                : Base64.getEncoder().encodeToString(bytes);
    }

    public static byte[] toByteArray(String text) {
        return toByteArray(text, false);
    }

    public static byte[] toByteArray(String text, boolean urlEncoded) {
        if (urlEncoded) {
            // The original URL decoder restores padding before .NET removes whitespace.
            text = text.replace('-', '+').replace('_', '/');
            text += switch (text.length() % 4) {
                case 0 -> "";
                case 2 -> "==";
                case 3 -> "=";
                default -> throw new IllegalArgumentException("Invalid Base64 URL length");
            };
        } else {
            text = text.replace(".", "");
        }

        text = text.replace(" ", "").replace("\t", "").replace("\r", "").replace("\n", "");
        // The JDK decoder accepts missing padding even in standard mode.
        if (text.length() % 4 != 0) {
            throw new IllegalArgumentException("Incomplete Base64 quartet");
        }
        return Base64.getDecoder().decode(text);
    }
}
