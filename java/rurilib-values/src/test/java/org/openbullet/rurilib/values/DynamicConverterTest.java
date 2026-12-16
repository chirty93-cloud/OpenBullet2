package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DynamicConverterTest {
    @Test
    void keepsNumericConversionRulesForBoxedValues() {
        assertTrue(DynamicConverter.toBoolean(-1));
        assertFalse(DynamicConverter.toBoolean(-1d));
        assertEquals(1, DynamicConverter.toInt(1.5f));
        assertEquals(2, DynamicConverter.toInt(1.5d));
        assertEquals(2L, DynamicConverter.toLong(1.5f));
        assertEquals(1f, DynamicConverter.toFloat(true));
        assertEquals(3d, DynamicConverter.toDouble(3L));
        assertThrows(ArithmeticException.class, () -> DynamicConverter.toInt(Long.MAX_VALUE));
    }

    @Test
    void usesUtf8ForTextAndLittleEndianForNumbers() {
        var bytes = DynamicConverter.toByteArray(42);
        assertArrayEquals(new byte[]{42, 0, 0, 0}, bytes);
        assertEquals(42, DynamicConverter.toInt(bytes));
        assertSame(bytes, DynamicConverter.toByteArray(bytes));
        assertEquals("żółć", DynamicConverter.format(DynamicConverter.toByteArray("żółć")));
        assertEquals(List.of("System.Byte[]"), DynamicConverter.toList(bytes));
    }

    @Test
    void preservesCollectionsAndParsesOnlyTheFirstString() {
        var list = List.of("1.5", "other");
        assertSame(list, DynamicConverter.toList(list));
        assertEquals(1.5, DynamicConverter.toDouble(list));
        var map = Map.of("a", "b");
        assertSame(map, DynamicConverter.toDictionary(map));
        assertEquals("{(a, b)}", DynamicConverter.format(map));
        assertEquals(Map.of("True", ""), DynamicConverter.toDictionary(true));
        assertEquals(12L, DynamicConverter.toLong("12"));
    }

    @Test
    void rejectsUnsupportedTypesAndNonStringElements() {
        assertThrows(IllegalArgumentException.class, () -> DynamicConverter.format(null));
        assertThrows(IllegalArgumentException.class, () -> DynamicConverter.toLong((short) 1));
        assertThrows(IllegalArgumentException.class, () -> DynamicConverter.toBoolean(Map.of()));
        assertThrows(IllegalArgumentException.class, () -> DynamicConverter.toInt(List.of("1", 2)));
        assertThrows(IllegalArgumentException.class, () -> DynamicConverter.toDictionary(Map.of("a", 1)));
        assertThrows(IllegalArgumentException.class, () -> DynamicConverter.toList(Map.of(1, "b")));
    }
}
