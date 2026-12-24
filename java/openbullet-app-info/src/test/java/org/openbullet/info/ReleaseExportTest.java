package org.openbullet.info;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ReleaseExportTest {
    @TempDir Path root;

    private ReleaseExport comparison(String body) {
        var notes = new ReleaseNotes("## 1.0.1 (2025-01-02)\n" + body + "\n## 1.0.0 (2025-01-01)\nPrevious");
        return new ReleaseExport("1.0.0", "1.0.1", notes.between("1.0.0", "1.0.1"));
    }

    @Test void markdownPreservesSourceAndNeverOverwrites() throws Exception {
        var target = root.resolve("Łódź.MD");
        var report = comparison("### Poprawki\n- Łódź");
        report.save(target);
        assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> comparison("Other").save(target));
        assertEquals("## 1.0.1 (2025-01-02)\n### Poprawki\n- Łódź\n", Files.readString(target));
    }

    @Test void htmlEscapesHeadingsAndText() throws Exception {
        var target = root.resolve("report.html");
        comparison("### <script>\nŁódź & <img src=x>").save(target);
        var html = Files.readString(target);
        assertTrue(html.contains("&lt;script&gt;"));
        assertTrue(html.contains("Łódź &amp; &lt;img src=x&gt;"));
        assertFalse(html.contains("<script>") || html.contains("Previous"));
    }

    @Test void pdfEmbedsFontAndPaginatesLongLines() throws Exception {
        var target = root.resolve("report.pdf");
        comparison("Zażółć gęślą jaźń\n" + "W".repeat(9000) + "\nKoniec").save(target);
        try (var doc = Loader.loadPDF(target.toFile())) {
            assertTrue(doc.getNumberOfPages() > 1);
            var resources = doc.getPage(0).getResources();
            assertTrue(resources.getFont(resources.getFontNames().iterator().next()).isEmbedded());
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("Zażółć gęślą jaźń") && text.contains("Koniec"));
            assertEquals(9000, text.chars().filter(c -> c == 'W').count());
        }
    }
}
