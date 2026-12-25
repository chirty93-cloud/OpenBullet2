package org.openbullet.reporting;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.reporting.DataQuality.Issue.*;

class DataQualityTest {
    @TempDir Path root;

    private DataQuality.Result check(String extension, String text) throws IOException {
        return DataQuality.inspect(Files.writeString(root.resolve("sample." + extension), text), ',', true);
    }

    @Test void csvHandlesBomEmbeddedLinesEscapedQuotesAndTrailingEmptyCells() throws IOException {
        var row = "\"a,b\n\"\"xy\"\"\",\r\n";
        var result = check("CSV", "\uFEFFname,value\r\n" + row + row);
        assertEquals(2, result.records());
        assertEquals(1, result.duplicates());
        assertEquals(2, result.emptyFields());
        assertEquals(0, result.errors());
        assertEquals(new DataQuality.Finding(2, DUPLICATE, 1), result.examples().getLast());
    }

    @Test void reportsInvalidHeaderWidthAndUnclosedQuote() throws IOException {
        var result = check("csv", "x,x\n1\n2,\"broken");
        assertEquals(java.util.List.of(HEADER, WIDTH, QUOTE),
                result.examples().stream().map(DataQuality.Finding::issue).toList());
    }

    @Test void supportsSemicolonWithoutHeader() throws IOException {
        var file = Files.writeString(root.resolve("test.csv"), "a;b\na;b\na;");
        var result = DataQuality.inspect(file, ';', false);
        assertEquals(3, result.records());
        assertEquals(1, result.duplicates());
        assertEquals(1, result.emptyFields());
    }

    @Test void txtPreservesSpacesChecksTabsAndControlCharacters() throws IOException {
        var result = check("txt", "a\tb\na\tb\na\t \nb\nx\t\0");
        assertEquals(5, result.records());
        assertEquals(1, result.duplicates());
        assertEquals(1, result.emptyFields());
        assertEquals(2, result.errors());
    }

    @Test void jsonPreservesTypesAndIgnoresObjectKeyOrder() throws IOException {
        var result = check("json", """
                [{"x":1,"y":[null," "]},{"y":[null," "],"x":1},{"x":"1","y":[]},{"z":0}]
                """);
        assertEquals(4, result.records());
        assertEquals(1, result.duplicates());
        assertEquals(5, result.emptyFields());
        assertEquals(1, result.errors());
    }

    @Test void identifiesRepeatedKeysInvalidSyntaxAndMissingData() throws IOException {
        assertEquals(KEYS, check("json", "{\"a\":1,\"a\":2}").examples().getFirst().issue());
        assertEquals(JSON, check("json", "[{\"a\":1},").examples().getLast().issue());
        assertEquals(JSON, check("json", "[" + "null,".repeat(150)).examples().getLast().issue());
        assertEquals(NO_DATA, check("json", "[]").examples().getFirst().issue());
        assertEquals(NO_DATA, check("csv", "a,b").examples().getFirst().issue());
    }

    @Test void rejectsBadEncodingAndLimitsNesting() throws IOException {
        var path = Files.write(root.resolve("test.txt"), new byte[]{(byte) 0xff});
        assertEquals(UTF8, DataQuality.inspect(path, ',', false).examples().getFirst().issue());
        assertThrows(IOException.class, () -> check("json", "[".repeat(80) + "]".repeat(80)));
    }

    @Test void boundsExamplesWithoutLosingCountsOrExposingContent() throws IOException {
        var result = check("txt", "private-value\n".repeat(10000));
        assertEquals(9999, result.duplicates());
        assertEquals(100, result.examples().size());
        assertFalse(result.toString().contains("private-value"));
    }
}
