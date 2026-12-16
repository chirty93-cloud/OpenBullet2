package org.openbullet.rurilib.values;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Byte representation used by .NET BitConverter on little-endian platforms.
 * Reads start at offset zero, ignore trailing bytes and reject short buffers.
 */
public final class PrimitiveConverter {
    private PrimitiveConverter() {}

    public static byte[] toByteArray(boolean value) {
        return new byte[]{(byte) (value ? 1 : 0)};
    }

    public static byte[] toByteArray(int value) {
        return ByteBuffer.allocate(Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array();
    }

    public static byte[] toByteArray(long value) {
        return ByteBuffer.allocate(Long.BYTES).order(ByteOrder.LITTLE_ENDIAN).putLong(value).array();
    }

    public static byte[] toByteArray(float value) {
        return toByteArray(Float.floatToRawIntBits(value));
    }

    public static byte[] toByteArray(double value) {
        return toByteArray(Double.doubleToRawLongBits(value));
    }

    public static boolean toBoolean(byte[] bytes) {
        return read(bytes, 1).get() != 0;
    }

    public static int toInt(byte[] bytes) {
        return read(bytes, Integer.BYTES).getInt();
    }

    public static long toLong(byte[] bytes) {
        return read(bytes, Long.BYTES).getLong();
    }

    public static float toFloat(byte[] bytes) {
        return Float.intBitsToFloat(toInt(bytes));
    }

    public static double toDouble(byte[] bytes) {
        return Double.longBitsToDouble(toLong(bytes));
    }

    private static ByteBuffer read(byte[] bytes, int required) {
        if (bytes.length < required) {
            throw new IllegalArgumentException("Expected at least " + required + " bytes, got " + bytes.length);
        }
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }
}
