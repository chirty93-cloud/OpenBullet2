package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class CommandLineArgumentParserTest {
    @Test
    void splitsWhitespaceAndPreservesQuotedFragments() {
        assertArrayEquals(new String[]{"one", "two", "name=Anna Kowalska", "a b!"},
                CommandLineArgumentParser.parse("one\ttwo  name=\"Anna Kowalska\" 'a b'!"));
    }

    @Test
    void onlyEscapesTheActiveQuoteAndBackslashInsideQuotes() {
        assertArrayEquals(new String[]{"a\"b", "c'd", "a\\b", "\\t", "x\\y"},
                CommandLineArgumentParser.parse("\"a\\\"b\" 'c\\'d' 'a\\\\b' '\\t' x\\y"));
    }

    @Test
    void keepsEmptyTokensAndResetsUnclosedQuotesBetweenSegments() {
        assertArrayEquals(new String[]{"", "", "a b", "c", "d"},
                CommandLineArgumentParser.parseMany("'' \"\" 'a b", null, " ", "c d"));
    }

    @Test
    void matchesDotNetWhitespace() {
        assertArrayEquals(new String[]{"a", "b", "c", "d\u001ce"},
                CommandLineArgumentParser.parse("a\u00a0b\u0085c\u2028d\u001ce"));
    }

    @Test
    void acceptsEmptyInput() {
        assertArrayEquals(new String[0], CommandLineArgumentParser.parse(null));
        assertArrayEquals(new String[0], CommandLineArgumentParser.parseMany());
    }
}
