package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScalarConverterTest {
    @Test
    void distinguishesIntegerAndFloatingPointBooleans() {
        assertTrue(ScalarConverter.toBoolean(-1));
        assertTrue(ScalarConverter.toBoolean(Long.MIN_VALUE));
        assertFalse(ScalarConverter.toBoolean(0));
        assertTrue(ScalarConverter.toBoolean(1.0f));
        assertFalse(ScalarConverter.toBoolean(-1.0));
        assertFalse(ScalarConverter.toBoolean(Math.nextUp(1.0)));
        assertFalse(ScalarConverter.toBoolean(Double.NaN));
    }

    @Test
    void mapsBooleanValuesToZeroAndOne() {
        assertEquals(1, ScalarConverter.toInt(true));
        assertEquals(0L, ScalarConverter.toLong(false));
        assertEquals(1.0f, ScalarConverter.toFloat(true));
        assertEquals(0.0, ScalarConverter.toDouble(false));
        assertEquals("True", ScalarConverter.format(true));
        assertEquals("False", ScalarConverter.format(false));
    }

    @ParameterizedTest
    @CsvSource({"1.5, 1, 2", "2.5, 2, 2", "3.5, 3, 4", "-1.7, -1, -2", "-2.5, -2, -2", "-3.5, -3, -4"})
    void onlyFloatToIntTruncates(double input, int truncated, int rounded) {
        assertEquals(truncated, ScalarConverter.toInt((float) input));
        assertEquals(rounded, ScalarConverter.toInt(input));
        assertEquals(rounded, ScalarConverter.toLong(input));
        assertEquals(rounded, ScalarConverter.toLong((float) input));
    }

    @Test
    void floatToIntSaturatesLikeTheDotNetTenCast() {
        assertEquals(0, ScalarConverter.toInt(Float.NaN));
        assertEquals(Integer.MAX_VALUE, ScalarConverter.toInt(Float.POSITIVE_INFINITY));
        assertEquals(Integer.MIN_VALUE, ScalarConverter.toInt(-Float.MAX_VALUE));
    }

    @Test
    void checksIntegerBoundsAfterRounding() {
        assertEquals(Integer.MIN_VALUE, ScalarConverter.toInt(-2147483648.5));
        assertEquals(Integer.MAX_VALUE, ScalarConverter.toInt(2147483647.4));
        assertThrows(ArithmeticException.class, () -> ScalarConverter.toInt(2147483647.5));
        assertThrows(ArithmeticException.class, () -> ScalarConverter.toInt(-2147483649L));
        assertThrows(ArithmeticException.class, () -> ScalarConverter.toInt(Long.MAX_VALUE));
    }

    @Test
    void preservesTheLastRepresentableDoubleBelowTwoToThePowerOf63() {
        assertEquals(Long.MAX_VALUE, ScalarConverter.toLong(Long.MAX_VALUE));
        assertEquals(Long.MIN_VALUE, ScalarConverter.toLong(-0x1p63));
        assertEquals(Long.MAX_VALUE - 1023, ScalarConverter.toLong(Math.nextDown(0x1p63)));
        assertThrows(ArithmeticException.class, () -> ScalarConverter.toLong(0x1p63));
        assertThrows(ArithmeticException.class, () -> ScalarConverter.toLong(Math.nextDown(-0x1p63)));
    }

    @ParameterizedTest
    @ValueSource(doubles = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void rejectsNonFiniteCheckedConversions(double value) {
        assertThrows(ArithmeticException.class, () -> ScalarConverter.toInt(value));
        assertThrows(ArithmeticException.class, () -> ScalarConverter.toLong(value));
        assertThrows(ArithmeticException.class, () -> ScalarConverter.toLong((float) value));
    }

    @Test
    void convertsDirectlyBetweenNumericWidths() {
        assertEquals(16777216f, ScalarConverter.toFloat(16777217L));
        assertEquals(16777217d, ScalarConverter.toDouble(16777217L));
        assertEquals(Float.POSITIVE_INFINITY, ScalarConverter.toFloat(Double.MAX_VALUE));
        assertEquals(-0.0, ScalarConverter.toDouble(-0.0f));
    }

    @Test
    void formatsWithTheSourcePrecisionAndEvenMidpointRounding() {
        assertEquals("3.141593", ScalarConverter.format((float) Math.PI));
        assertEquals("3.14159265358979", ScalarConverter.format(Math.PI));
        assertEquals("3453.12817382812", ScalarConverter.format(3453.128173828125));
        assertEquals("-2237256", ScalarConverter.format(-2237256.5f));
        assertEquals("9223372036854775807", ScalarConverter.format(Long.MAX_VALUE));
    }

    @Test
    void limitsFractionalPlacesAndPreservesNegativeZero() {
        assertEquals("0." + "0".repeat(80) + "1", ScalarConverter.format(5e-82));
        assertEquals("0", ScalarConverter.format(Double.MIN_VALUE));
        assertEquals("-0", ScalarConverter.format(-1e-90));
        assertEquals("-0", ScalarConverter.format(-0.0f));
        assertEquals("1" + "0".repeat(25), ScalarConverter.format(1e25));
        assertEquals("NaN", ScalarConverter.format(Double.NaN));
        assertEquals("-Infinity", ScalarConverter.format(Float.NEGATIVE_INFINITY));
    }
}
