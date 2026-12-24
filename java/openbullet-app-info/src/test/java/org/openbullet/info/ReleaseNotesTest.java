package org.openbullet.info;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReleaseNotesTest {
    @Test void packagedHistoryMatchesEveryRepositoryHeading() throws Exception {
        var source = Files.readString(Path.of("../../CHANGELOG.md"));
        var notes = ReleaseNotes.bundled();
        assertEquals(source, notes.markdown());
        assertEquals(source.lines().filter(line -> line.startsWith("## ")).toList(),
                notes.releases().stream().map(r -> "## " + r.title()).toList());
        assertThrows(UnsupportedOperationException.class, notes.releases()::clear);
    }

    @Test void literalSearchPreservesDocumentOrderAndReleaseBoundaries() {
        var notes = new ReleaseNotes("\uFEFF## 1.0.10 (2025-01-02)\r\n### Łódź [.*]\r\n"
                + "## 1.0.1 (2025-01-02)\r\nOlder");
        assertEquals("1.0.10", notes.search(" łÓDŹ ").getFirst().version());
        assertEquals(1, notes.search(".*").size());
        assertEquals(2, notes.search("2025-01").size());
        assertFalse(notes.releases().getFirst().markdown().contains("Older"));
        assertTrue(notes.search("missing").isEmpty());
        assertEquals(notes.releases(), notes.search(" "));
    }

    @Test void malformedOrAmbiguousHistoryIsRejected() {
        assertThrows(IllegalStateException.class, () -> new ReleaseNotes("missing"));
        assertThrows(java.time.DateTimeException.class, () -> new ReleaseNotes("## 1.0.0 (2025-02-29)"));
        String heading = "## 1.0.0 (2025-01-01)\n";
        assertThrows(IllegalStateException.class, () -> new ReleaseNotes(heading + heading));
    }

    @Test void comparisonUsesDocumentOrderEvenOnTheSameDay() {
        var notes = new ReleaseNotes("## 1.0.10 (2025-01-02)\r\nNew\r\n"
                + "## 1.0.9 (2025-01-02)\r\nMiddle\r\n## 1.0.1 (2025-01-01)\r\nOld");
        var entries = notes.between("1.0.1", "1.0.10");
        assertEquals(notes.releases().subList(0, 2), entries);
        assertEquals("## 1.0.10 (2025-01-02)\r\nNew\n\n## 1.0.9 (2025-01-02)\r\nMiddle",
                ReleaseNotes.markdown(entries));
        assertTrue(ReleaseNotes.search(entries, "Old").isEmpty());
        assertThrows(UnsupportedOperationException.class, entries::clear);
    }

    @Test void comparisonDistinguishesEmptyReversedAndUnknownRanges() {
        var notes = ReleaseNotes.bundled();
        assertTrue(notes.between("0.3.0", "0.3.0").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> notes.between("0.3.0", "0.2.5"));
        assertThrows(java.util.NoSuchElementException.class, () -> notes.between("0.2", "0.3.0"));
        assertThrows(java.util.NoSuchElementException.class, () -> notes.between("0.2.5", "missing"));
    }
}
