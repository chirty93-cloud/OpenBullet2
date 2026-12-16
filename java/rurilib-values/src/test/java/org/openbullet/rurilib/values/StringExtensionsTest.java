package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StringExtensionsTest {
    @Test
    void padsOnlyIncompleteGroups() {
        assertEquals("EEEEABCD", StringExtensions.padLeftToNearestMultiple("ABCD", 8, 'E'));
        assertEquals("00001101", StringExtensions.padLeftToNearestMultiple("1101", 8));
        assertEquals("abcd", StringExtensions.padLeftToNearestMultiple("abcd", 2));
        assertEquals("", StringExtensions.padLeftToNearestMultiple("", 3));
    }

    @Test
    void splitsByUtf16CodeUnitAndAllowsAnOptionalShortTail() {
        assertArrayEquals(new String[]{"ab", "🌍", "z"}, StringExtensions.splitInChunks("ab🌍z", 2));
        assertArrayEquals(new String[]{"a", "b"}, StringExtensions.splitInChunks("ab", 1, false));
        assertArrayEquals(new String[0], StringExtensions.splitInChunks("", 3));
        assertArrayEquals(new String[]{"abc"}, StringExtensions.splitInChunks("abc", Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> StringExtensions.splitInChunks("abc", 2, false));
    }

    @ParameterizedTest
    @CsvSource({"hel,llo,hello", "abc,bc,abc", "aa,aaa,aaa", "ab,cd,abcd", "'',xyz,xyz", "x,'',x"})
    void addsOnlyTheMissingSuffix(String text, String ending, String expected) {
        assertEquals(expected, StringExtensions.withEnding(text, ending));
    }

    @Test
    void excludesPartialSurrogatePairsFromSuffixMatches() {
        assertEquals("abc", StringExtensions.withEnding(null, "abc"));
        assertEquals("🚀\ude80", StringExtensions.withEnding("🚀", "\ude80"));
        assertEquals("🚀🌍x", StringExtensions.withEnding("🚀🌍", "🌍x"));
    }

    @Test
    void readsTheRightmostCodeUnits() {
        assertEquals("llo", StringExtensions.rightMostCharacters("hello", 3));
        assertEquals("", StringExtensions.rightMostCharacters("a", 0));
        assertEquals("abc", StringExtensions.rightMostCharacters("abc", 4));
        assertEquals("\ude80", StringExtensions.rightMostCharacters("🚀", 1));
    }

    @Test
    void appendsTruncationMarkerOnlyWhenNeeded() {
        assertEquals("ab [...]", StringExtensions.truncatePretty("abcd", 2));
        assertEquals("ab", StringExtensions.truncatePretty("ab", 2));
        assertEquals(" [...]", StringExtensions.truncatePretty("a", 0));
    }

    @Test
    void countsNonOverlappingCaseSensitiveMatches() {
        assertEquals(2, StringExtensions.countOccurrences("aaaaa", "aa"));
        assertEquals(1, StringExtensions.countOccurrences("Abab", "ab"));
        assertEquals(0, StringExtensions.countOccurrences("", "x"));
    }

    @Test
    void countsBlankLinesAndTreatsLoneCarriageReturnAsText() {
        assertEquals(1, StringExtensions.countLines(""));
        assertEquals(4, StringExtensions.countLines("one\r\ntwo\n\rthree\n"));
    }

    @Test
    void resolvesEscapesAndPreservesEscapedBackslashes() {
        assertEquals("a\r\nb\tc\n", StringExtensions.unescape("a\\r\\nb\\tc\\n"));
        assertEquals("\\n\\t\\r\\n", StringExtensions.unescape("\\\\n\\\\t\\\\r\\\\n"));
        assertEquals(System.lineSeparator().repeat(2), StringExtensions.unescape("\\r\\n\\n", true));
    }

    @Test
    void formatsNamesUsingTheOriginalCapitalBoundaries() {
        assertEquals("Readable Name", StringExtensions.toReadableName("readableName"));
        assertEquals("My HTTP Server", StringExtensions.toReadableName("myHTTPServer"));
        assertEquals("EndABC", StringExtensions.toReadableName("endABC"));
        assertEquals("", StringExtensions.toReadableName(""));
    }

    @Test
    void rejectsInvalidWidthsAndEmptySearchTerms() {
        assertThrows(IllegalArgumentException.class, () -> StringExtensions.padLeftToNearestMultiple("x", 0));
        assertThrows(IllegalArgumentException.class, () -> StringExtensions.splitInChunks("x", -1));
        assertThrows(IllegalArgumentException.class, () -> StringExtensions.truncatePretty("x", -1));
        assertThrows(IllegalArgumentException.class, () -> StringExtensions.rightMostCharacters("x", -1));
        assertThrows(IllegalArgumentException.class, () -> StringExtensions.countOccurrences("x", ""));
    }

    @Test
    void beautifiesNamesWithoutCollapsingSeparators() {
        assertEquals(" Łódź  Żółć ", StringExtensions.beautifyName("_ŁÓDŹ--żÓŁĆ."));
        assertEquals("Foo 2Bar A12bc", StringExtensions.beautifyName("FOO_2bar-a12Bc"));
        assertEquals("", StringExtensions.beautifyName(""));
    }

    @Test
    void replacesEachNonAlphanumericUtf16Unit() {
        assertEquals("A  B", StringExtensions.beautifyName("a😀b"));
        assertEquals("ǲawn", StringExtensions.beautifyName("ǳawn"));
    }
}
