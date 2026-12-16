package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class Utf8ConverterTest {
    @Test
    void convertsUnicodeWithoutAddingOrRemovingABom() {
        String text = "\ufeffZażółć 🌍\0";
        byte[] expected = HexFormat.of().parseHex("efbbbf5a61c5bcc3b3c582c48720f09f8c8d00");
        assertArrayEquals(expected, Utf8Converter.toByteArray(text));
        assertEquals(text, Utf8Converter.fromByteArray(expected));
    }

    @Test
    void replacesUnpairedSurrogatesButPreservesValidPairs() {
        assertArrayEquals(HexFormat.of().parseHex("efbfbdf09f8f80efbfbd"),
                Utf8Converter.toByteArray("\ud800🏀\udc00"));
    }

    @ParameterizedTest
    @CsvSource({"eda080,\ufffd\ufffd\ufffd", "edbfbf,\ufffd\ufffd\ufffd", "eda0,\ufffd\ufffd",
            "e282,\ufffd", "c328,\ufffd(", "f0808080,\ufffd\ufffd\ufffd\ufffd", "ed9fbf,\ud7ff"})
    void matchesDotNetDecodingWithoutMutatingTheInput(String hex, String expected) {
        byte[] input = HexFormat.of().parseHex(hex);
        assertEquals(expected, Utf8Converter.fromByteArray(input));
        assertEquals(hex, HexFormat.of().formatHex(input));
    }
}
