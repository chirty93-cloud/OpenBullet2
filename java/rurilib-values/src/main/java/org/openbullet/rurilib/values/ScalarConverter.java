package org.openbullet.rurilib.values;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** Primitive conversions and invariant text output for the RuriLib scalar extensions. */
public final class ScalarConverter {
    private static final MathContext SINGLE_PRECISION = new MathContext(7, RoundingMode.HALF_EVEN);
    private static final MathContext DOUBLE_PRECISION = new MathContext(15, RoundingMode.HALF_EVEN);
    private static final int FRACTION_DIGITS = 81;

    private ScalarConverter() {}

    public static boolean toBoolean(long value) {
        return value != 0;
    }

    public static boolean toBoolean(double value) {
        return value == 1.0;
    }

    public static int toInt(boolean value) {
        return value ? 1 : 0;
    }

    public static int toInt(long value) {
        return Math.toIntExact(value);
    }

    // FloatExtensions.AsInt uses a cast, including saturation on .NET 10.
    public static int toInt(float value) {
        return (int) value;
    }

    // DoubleExtensions.AsInt uses Convert.ToInt32: round ties to even, then check range.
    public static int toInt(double value) {
        return Math.toIntExact(toLong(value));
    }

    public static long toLong(boolean value) {
        return toInt(value);
    }

    public static long toLong(long value) {
        return value;
    }

    public static long toLong(double value) {
        double rounded = Math.rint(value);
        // Long.MAX_VALUE itself rounds to 2^63 as a double. Use an exclusive upper bound.
        if (!(rounded >= -0x1p63 && rounded < 0x1p63)) {
            throw new ArithmeticException("Value outside signed 64-bit range");
        }
        return (long) rounded;
    }

    public static float toFloat(boolean value) {
        return toInt(value);
    }

    public static float toFloat(long value) {
        return value;
    }

    public static float toFloat(double value) {
        return (float) value;
    }

    public static double toDouble(boolean value) {
        return toInt(value);
    }

    public static double toDouble(double value) {
        return value;
    }

    public static String format(boolean value) {
        return value ? "True" : "False";
    }

    public static String format(long value) {
        return Long.toString(value);
    }

    public static String format(float value) {
        return formatDecimal(value, SINGLE_PRECISION);
    }

    public static String format(double value) {
        return formatDecimal(value, DOUBLE_PRECISION);
    }

    private static String formatDecimal(double value, MathContext precision) {
        if (!Double.isFinite(value)) {
            return Double.toString(value);
        }
        // The source custom format has 81 optional places after the decimal point.
        BigDecimal decimal = new BigDecimal(value, precision);
        if (decimal.scale() > FRACTION_DIGITS) {
            decimal = decimal.setScale(FRACTION_DIGITS, RoundingMode.HALF_UP);
        }
        if (decimal.signum() == 0 && Math.copySign(1.0, value) < 0) {
            return "-0";
        }
        return decimal.stripTrailingZeros().toPlainString();
    }
}
