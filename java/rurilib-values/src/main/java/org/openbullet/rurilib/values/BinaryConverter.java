package org.openbullet.rurilib.values;

/** Binary strings, most significant bit first, with optional spaces between digits. */
public final class BinaryConverter {
    private BinaryConverter() {}

    public static String toBinaryString(byte[] bytes) {
        var result = new StringBuilder(Math.multiplyExact(bytes.length, 8));
        for (byte value : bytes) {
            for (int bit = 7; bit >= 0; bit--) {
                result.append((value >>> bit) & 1);
            }
        }
        return result.toString();
    }

    public static byte[] toByteArray(String text) {
        return toByteArray(text, true);
    }

    public static byte[] toByteArray(String text, boolean addPadding) {
        String bits = text.replace(" ", "");
        int remainder = bits.length() % 8;
        if (remainder != 0) {
            if (!addPadding) {
                throw new IllegalArgumentException("Incomplete binary octet");
            }
            bits = "0".repeat(8 - remainder) + bits;
        }
        byte[] bytes = new byte[bits.length() / 8];
        for (int i = 0; i < bits.length(); i++) {
            char bit = bits.charAt(i);
            if (bit != '0' && bit != '1') {
                throw new IllegalArgumentException("Expected a binary digit at index " + i);
            }
            bytes[i / 8] = (byte) ((bytes[i / 8] << 1) | (bit - '0'));
        }
        return bytes;
    }
}
