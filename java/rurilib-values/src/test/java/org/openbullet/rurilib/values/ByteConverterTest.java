package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ByteConverterTest {
    @Test
    void standardBase64IgnoresDotsAndAsciiWhitespace() {
        assertArrayEquals("hello how are you?".getBytes(UTF_8),
                Base64Converter.toByteArray(" aGVsbG8gaG93I.GFy\tZSB5b3U/\r\n"));
    }

    @Test
    void usesDistinctBase64AlphabetsAndPaddingRules() {
        byte[] bytes = {(byte) 0xfb, (byte) 0xff};
        assertEquals("+/8=", Base64Converter.toBase64String(bytes));
        assertEquals("-_8", Base64Converter.toBase64String(bytes, true));
        assertArrayEquals(bytes, Base64Converter.toByteArray("+/8="));
        assertArrayEquals(bytes, Base64Converter.toByteArray("-_8", true));
        assertArrayEquals(bytes, Base64Converter.toByteArray("-_8=", true));
        assertArrayEquals(bytes, Base64Converter.toByteArray("+/8", true));
        assertArrayEquals(new byte[]{97}, Base64Converter.toByteArray("YQ", true));
    }

    @ParameterizedTest
    @ValueSource(strings = {"YQ", "YQ=", "Y?==", "YQ==YQ==", "-_8=", "YQ\u000b=="})
    void rejectsMalformedStandardBase64(String text) {
        assertThrows(IllegalArgumentException.class, () -> Base64Converter.toByteArray(text));
    }

    @ParameterizedTest
    @ValueSource(strings = {"A", "A.Q=", "!!!!"})
    void rejectsMalformedUrlBase64(String text) {
        assertThrows(IllegalArgumentException.class, () -> Base64Converter.toByteArray(text, true));
    }

    @Test
    void hexNormalizesCaseSpacesAndPrefixesBeforeLeftPadding() {
        assertEquals("a16f", HexConverter.toHexString(HexConverter.toByteArray("A16F")));
        assertArrayEquals(new byte[]{10, 22}, HexConverter.toByteArray("0xA 0x16"));
        assertArrayEquals(new byte[]{(byte) 0xff, 0}, HexConverter.toByteArray("FF 00", false));
        assertThrows(IllegalArgumentException.class, () -> HexConverter.toByteArray("A16", false));
        assertThrows(IllegalArgumentException.class, () -> HexConverter.toByteArray("0xGG"));
    }

    @Test
    void binaryPadsOnTheLeftOfTheWholeString() {
        assertEquals("00101101", BinaryConverter.toBinaryString(new byte[]{45}));
        assertArrayEquals(new byte[]{13}, BinaryConverter.toByteArray("1101"));
        assertArrayEquals(new byte[]{1, (byte) 0x80}, BinaryConverter.toByteArray("11 0000000"));
        assertArrayEquals(new byte[]{45}, BinaryConverter.toByteArray("0010 1101", false));
        assertThrows(IllegalArgumentException.class, () -> BinaryConverter.toByteArray("1101", false));
        assertThrows(IllegalArgumentException.class, () -> BinaryConverter.toByteArray("00000002"));
    }

    @Test
    void roundTripsEveryByteValue() {
        byte[] bytes = new byte[256];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) i;
        }
        assertArrayEquals(bytes, BinaryConverter.toByteArray(BinaryConverter.toBinaryString(bytes), false));
        assertArrayEquals(bytes, HexConverter.toByteArray(HexConverter.toHexString(bytes), false));
        assertArrayEquals(bytes, Base64Converter.toByteArray(Base64Converter.toBase64String(bytes)));
        assertArrayEquals(bytes, Base64Converter.toByteArray(Base64Converter.toBase64String(bytes, true), true));
    }

    @Test
    void emptyRepresentationsDecodeToEmptyArrays() {
        assertArrayEquals(new byte[0], BinaryConverter.toByteArray(" "));
        assertArrayEquals(new byte[0], HexConverter.toByteArray("0x"));
        assertArrayEquals(new byte[0], Base64Converter.toByteArray("."));
        assertArrayEquals(new byte[0], Base64Converter.toByteArray("", true));
    }
}
