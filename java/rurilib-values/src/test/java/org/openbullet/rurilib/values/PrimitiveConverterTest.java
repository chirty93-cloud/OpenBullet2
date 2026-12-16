package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrimitiveConverterTest {
    private static final HexFormat HEX = HexFormat.of();

    @Test
    void encodesBooleansAsOneByteAndReadsAnyNonzeroValue() {
        assertArrayEquals(new byte[]{1}, PrimitiveConverter.toByteArray(true));
        assertArrayEquals(new byte[]{0}, PrimitiveConverter.toByteArray(false));
        assertTrue(PrimitiveConverter.toBoolean(new byte[]{-1, 0}));
        assertFalse(PrimitiveConverter.toBoolean(new byte[]{0, 1}));
    }

    @Test
    void readsOnlyTheFirstValueInLittleEndianOrder() {
        var bytes = HEX.parseHex("78563412efcdab89ff");
        assertEquals(0x12345678, PrimitiveConverter.toInt(bytes));
        assertEquals(0x89abcdef12345678L, PrimitiveConverter.toLong(bytes));
        assertEquals("78563412", HEX.formatHex(PrimitiveConverter.toByteArray(0x12345678)));
        assertEquals("78563412efcdab89", HEX.formatHex(PrimitiveConverter.toByteArray(0x89abcdef12345678L)));
    }

    @Test
    void preservesSignedExtremes() {
        assertEquals("00000080", HEX.formatHex(PrimitiveConverter.toByteArray(Integer.MIN_VALUE)));
        assertEquals("ffffffffffffff7f", HEX.formatHex(PrimitiveConverter.toByteArray(Long.MAX_VALUE)));
        assertEquals(Long.MIN_VALUE, PrimitiveConverter.toLong(HEX.parseHex("0000000000000080")));
        assertEquals(-1, PrimitiveConverter.toInt(HEX.parseHex("ffffffff")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0000803f", "00000080", "000080ff", "0100c07f", "01000000"})
    void preservesFloatBitsIncludingNaNPayload(String expected) {
        float value = PrimitiveConverter.toFloat(HEX.parseHex(expected));
        assertEquals(expected, HEX.formatHex(PrimitiveConverter.toByteArray(value)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"000000000000f03f", "0000000000000080", "000000000000f07f",
            "010000000000f87f", "0100000000000000"})
    void preservesDoubleBitsIncludingNaNPayload(String expected) {
        double value = PrimitiveConverter.toDouble(HEX.parseHex(expected));
        assertEquals(expected, HEX.formatHex(PrimitiveConverter.toByteArray(value)));
    }

    @Test
    void usesDotNetFloatingPointLayout() {
        assertEquals(-2.5f, PrimitiveConverter.toFloat(HEX.parseHex("000020c0")));
        assertEquals(1.5d, PrimitiveConverter.toDouble(HEX.parseHex("000000000000f83f")));
        assertEquals("0000803f", HEX.formatHex(PrimitiveConverter.toByteArray(1.0f)));
        assertEquals("000000000000f03f", HEX.formatHex(PrimitiveConverter.toByteArray(1.0d)));
    }

    @Test
    void rejectsShortBuffers() {
        assertThrows(IllegalArgumentException.class, () -> PrimitiveConverter.toBoolean(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> PrimitiveConverter.toInt(new byte[3]));
        assertThrows(IllegalArgumentException.class, () -> PrimitiveConverter.toLong(new byte[7]));
        assertThrows(IllegalArgumentException.class, () -> PrimitiveConverter.toFloat(new byte[3]));
        assertThrows(IllegalArgumentException.class, () -> PrimitiveConverter.toDouble(new byte[7]));
    }
}
