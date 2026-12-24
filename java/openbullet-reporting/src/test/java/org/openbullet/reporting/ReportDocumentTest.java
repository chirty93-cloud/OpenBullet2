package org.openbullet.reporting;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ReportDocumentTest {
    @TempDir Path root;

    @Test void documentSnapshotsOnlyCompletedSections() {
        var builder = new CheckReport("Checks").add("Settings", "skipped", null);
        var first = builder.document();
        builder.add("Database", "failed", new CheckReport.Counts(7, 0, 3));
        assertEquals("## Settings\nskipped", first.markdown());
        assertTrue(builder.document().markdown().contains("Foreign key violations: 3"));
        assertThrows(UnsupportedOperationException.class, () -> first.sections().clear());
    }

    @Test void invalidMetricsAndEmptyReportsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CheckReport.Counts(7, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new CheckReport("Checks").document());
        assertThrows(IllegalArgumentException.class, () -> new ReportDocument.Section("a\nb", "status"));
    }

    @Test void everyFormatPreservesUnicodeAndExistingFiles() throws Exception {
        var report = new CheckReport("Diagnostyka").add("Łódź <&>", "Zażółć", null).document();
        for (var format : ReportDocument.Format.values()) {
            var target = root.resolve("raport" + format.suffix);
            report.save(target);
            assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> report.save(target));
            if (format == ReportDocument.Format.PDF) {
                try (var doc = org.apache.pdfbox.Loader.loadPDF(target.toFile())) {
                    assertTrue(new org.apache.pdfbox.text.PDFTextStripper().getText(doc).contains("Zażółć"));
                }
            } else {
                assertTrue(Files.readString(target).contains("Zażółć"));
            }
        }
        assertTrue(Files.readString(root.resolve("raport.html")).contains("Łódź &lt;&amp;&gt;"));
    }
}
