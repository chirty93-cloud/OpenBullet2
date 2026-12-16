package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScalarParserTest {
    @Test
    void parsesOnlyBooleanLiteralsIgnoringCaseAndPadding() {
        assertTrue(ScalarParser.parseBoolean(" \tTrUe\0"));
        assertFalse(ScalarParser.parseBoolean("\u00a0FALSE\r\n"));
        assertThrows(IllegalArgumentException.class, () -> ScalarParser.parseBoolean("1"));
        assertThrows(IllegalArgumentException.class, () -> ScalarParser.parseBoolean("False!"));
    }

    @Test
    void acceptsSignedIntegersAndTrailingNulls() {
        assertEquals(17, ScalarParser.parseInt(" \t+0017\n\0"));
        assertEquals(Integer.MIN_VALUE, ScalarParser.parseInt("-2147483648"));
        assertEquals(Long.MAX_VALUE, ScalarParser.parseLong("9223372036854775807"));
        assertEquals(Long.MIN_VALUE, ScalarParser.parseLong("-9223372036854775808"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "+ 1", "１２", "1.0", "1,000", "1e2", "0x12", "1\0 "})
    void rejectsInvalidIntegerSyntax(String input) {
        assertThrows(NumberFormatException.class, () -> ScalarParser.parseInt(input));
        assertThrows(NumberFormatException.class, () -> ScalarParser.parseLong(input));
    }

    @Test
    void distinguishesOverflowFromInvalidSyntax() {
        assertThrows(ArithmeticException.class, () -> ScalarParser.parseInt("2147483648"));
        assertThrows(ArithmeticException.class, () -> ScalarParser.parseInt("-2147483649"));
        assertThrows(ArithmeticException.class, () -> ScalarParser.parseLong("9223372036854775808"));
        assertThrows(ArithmeticException.class, () -> ScalarParser.parseLong("-9223372036854775809"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "1,5|15", "1,,2|12", "1,234.50|1234.5", ".5|0.5", "1.e-3|0.001", "1.2e+2-| -120",
            "(1 )|-1", "(¤1,000.00)|-1000", "¤ 22.1|22.1", "2-¤|-2", "2¤-| -2", "12 +|12"
    })
    void acceptsInvariantNumberStyles(String input, double expected) {
        assertEquals(expected, ScalarParser.parseDouble(input));
        assertEquals((float) expected, ScalarParser.parseFloat(input));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", ".", ",5", "1e", "1.2,3", "0x1.2p2", "10d", "1f", "1_000",
            "−1", "９", "- 2", "( 2)", "2(3)", "¤¤1", "(2)-", "$2", "1++", "1 2"})
    void rejectsMalformedNumbersAndJavaSpecificLiterals(String input) {
        assertThrows(NumberFormatException.class, () -> ScalarParser.parseDouble(input));
        assertThrows(NumberFormatException.class, () -> ScalarParser.parseFloat(input));
    }

    @Test
    void handlesSpecialValuesOverflowAndUnderflow() {
        assertTrue(Float.isNaN(ScalarParser.parseFloat(" -nAn ")));
        assertEquals(Double.POSITIVE_INFINITY, ScalarParser.parseDouble("+Infinity"));
        assertEquals(Float.NEGATIVE_INFINITY, ScalarParser.parseFloat("-infinity"));
        assertEquals(Double.POSITIVE_INFINITY, ScalarParser.parseDouble("2e309"));
        assertEquals(-0.0f, ScalarParser.parseFloat("-1e-100"));
        assertEquals(-0.0, ScalarParser.parseDouble("-0"));
    }
}
