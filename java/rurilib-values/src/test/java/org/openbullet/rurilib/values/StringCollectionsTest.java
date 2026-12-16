package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StringCollectionsTest {
    @Test
    void emptyListSuppliesDefaults() {
        List<String> empty = List.of();
        assertFalse(StringCollections.toBoolean(empty));
        assertEquals(0, StringCollections.toInt(empty));
        assertEquals(0L, StringCollections.toLong(empty));
        assertEquals(0.0f, StringCollections.toFloat(empty));
        assertEquals(0.0, StringCollections.toDouble(empty));
        assertArrayEquals(new byte[0], StringCollections.toByteArray(empty));
        assertEquals("[]", StringCollections.format(empty));
        assertTrue(StringCollections.toDictionary(empty).isEmpty());
    }

    @Test
    void emptyStringIsStillAnElement() {
        var values = List.of("", "42");
        assertThrows(IllegalArgumentException.class, () -> StringCollections.toBoolean(values));
        assertThrows(NumberFormatException.class, () -> StringCollections.toInt(values));
        assertThrows(NumberFormatException.class, () -> StringCollections.toLong(values));
        assertThrows(NumberFormatException.class, () -> StringCollections.toFloat(values));
        assertThrows(NumberFormatException.class, () -> StringCollections.toDouble(values));
        assertArrayEquals(new byte[0], StringCollections.toByteArray(values));
        assertEquals("[, 42]", StringCollections.format(values));
    }

    @Test
    void scalarConversionsUseOnlyTheFirstItem() {
        assertTrue(StringCollections.toBoolean(List.of(" TrUe ", "false")));
        assertEquals(-10, StringCollections.toInt(List.of("-10", "x")));
        assertEquals(Long.MAX_VALUE, StringCollections.toLong(List.of("9223372036854775807", "0")));
        assertEquals(-1.25f, StringCollections.toFloat(List.of("(1.25)", "0")));
        assertEquals(15.0, StringCollections.toDouble(List.of("1,5", "2.0")));
        assertArrayEquals("Zażółć 🌍".getBytes(UTF_8), StringCollections.toByteArray(List.of("Zażółć 🌍", "x")));
    }

    @Test
    void propagatesOverflowInsteadOfTryingTheNextElement() {
        assertThrows(ArithmeticException.class, () -> StringCollections.toInt(List.of("2147483648", "1")));
        assertThrows(ArithmeticException.class, () -> StringCollections.toLong(List.of("-9223372036854775809", "2")));
    }

    @Test
    void formatsWithoutEscapingOrDeduplicatingElements() {
        assertEquals("[x, y, (z), x, y, ]", StringCollections.format(List.of("x, y", "(z)", "x, y", "")));
        assertEquals("[a, , b]", StringCollections.format(Arrays.asList("a", null, "b")));
    }

    @Test
    void preservesOrderCaseAndDistinctUnicodeSequences() {
        var keys = new LinkedList<>(List.of("z", "A", "a", "", "é", "e\u0301"));
        var result = StringCollections.toDictionary(keys);
        assertEquals(keys, new ArrayList<>(result.keySet()));
        assertTrue(result.values().stream().allMatch(String::isEmpty));
        result.put("new", "value");
        assertEquals("new", result.lastEntry().getKey());
        assertEquals(6, keys.size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "A", "a, b", "🌍"})
    void rejectsDuplicateKeysWithoutModifyingTheInput(String repeated) {
        var keys = new ArrayList<>(List.of(repeated, "middle", repeated));
        assertThrows(IllegalArgumentException.class, () -> StringCollections.toDictionary(keys));
        assertEquals(List.of(repeated, "middle", repeated), keys);
    }

    @Test
    void rejectsNullKeysAfterCheckingUniqueness() {
        assertThrows(NullPointerException.class, () -> StringCollections.toDictionary(Arrays.asList(null, "ok")));
        assertThrows(IllegalArgumentException.class, () -> StringCollections.toDictionary(Arrays.asList(null, "x", "x")));
        var invalid = new LinkedHashMap<String, String>();
        invalid.put(null, "value");
        assertThrows(NullPointerException.class, () -> StringCollections.toList(invalid));
        assertThrows(NullPointerException.class, () -> StringCollections.format(invalid));
    }

    @Test
    void emptyDictionaryProducesNoPairs() {
        Map<String, String> empty = Map.of();
        assertEquals("{}", StringCollections.format(empty));
        assertTrue(StringCollections.toList(empty).isEmpty());
    }

    @Test
    void keepsDictionaryIterationOrderAndLiteralDelimiters() {
        var entries = new LinkedHashMap<String, String>();
        entries.put("z", "one, two");
        entries.put("a", null);
        entries.put("", "(value)");
        assertEquals("{(z, one, two), (a, ), (, (value))}", StringCollections.format(entries));
        var pairs = StringCollections.toList(entries);
        assertEquals(List.of("z, one, two", "a, ", ", (value)"), pairs);
        pairs.clear();
        assertEquals(3, entries.size());
        assertEquals(List.of(", (value)", "a, ", "z, one, two"), StringCollections.toList(entries.reversed()));
    }

    @Test
    void listToDictionaryToListProducesPairsRatherThanOriginalKeys() {
        var entries = StringCollections.toDictionary(List.of("blue", "red"));
        assertEquals("{(blue, ), (red, )}", StringCollections.format(entries));
        assertEquals(List.of("blue, ", "red, "), StringCollections.toList(entries));
    }

    @Test
    void scalarCollectionsReuseInvariantFormatting() {
        assertEquals(List.of("True"), StringCollections.toList(true));
        assertEquals(List.of("-42"), StringCollections.toList(-42));
        assertEquals(List.of("9223372036854775807"), StringCollections.toList(Long.MAX_VALUE));
        assertEquals(List.of("3.141593"), StringCollections.toList((float) Math.PI));
        assertEquals(List.of("3.14159265358979"), StringCollections.toList(Math.PI));
        assertEquals(Map.of("False", ""), StringCollections.toDictionary(false));
        assertEquals(Map.of("42", ""), StringCollections.toDictionary(42L));
        assertEquals(Map.of("3.141593", ""), StringCollections.toDictionary((float) Math.PI));
        assertEquals(Map.of("3.14159265358979", ""), StringCollections.toDictionary(Math.PI));
    }

    @Test
    void scalarResultsAreMutableAndIndependent() {
        var first = StringCollections.toList("text");
        first.add("more");
        assertEquals(List.of("text"), StringCollections.toList("text"));
        var second = StringCollections.toDictionary("text");
        second.put("other", "value");
        assertEquals(Map.of("text", ""), StringCollections.toDictionary("text"));
    }

    @Test
    void byteArraysUseTheDotNetTypeLabelEvenWhenTheyContainText() {
        byte[] bytes = "AB".getBytes(UTF_8);
        assertEquals(List.of("System.Byte[]"), StringCollections.toList(bytes));
        assertEquals(Map.of("System.Byte[]", ""), StringCollections.toDictionary(bytes));
        assertEquals(List.of("System.Byte[]"), StringCollections.toList(new byte[0]));
    }
}
