package org.openbullet.reporting;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TrendChartTest {
    private final TrendChart series = new TrendChart("Łódź <&>", List.of(
            new TrendChart.Point(3, 0L), new TrendChart.Point(5, null), new TrendChart.Point(6, 8L)));

    @Test void statisticsDistinguishGapsFromZeroAndHandleOnePoint() {
        assertEquals(2, series.measured());
        assertEquals(4, series.average());
        assertEquals(8, series.maximum());
        assertEquals(1, series.height(2));
        var single = new TrendChart("Zero", List.of(new TrendChart.Point(8, 0L)));
        assertEquals(.5, single.x(0));
        assertEquals(0, single.height(0));
        assertEquals(0, new TrendChart("Missing", List.of(new TrendChart.Point(9, null))).measured());
    }

    @Test void allFormatsIncludeBothChartsWithNoLineAcrossGap(@TempDir Path root) throws Exception {
        var other = new TrendChart("Keys", List.of(new TrendChart.Point(3, 1L), new TrendChart.Point(6, 2L)));
        var doc = new ReportDocument("Summary", List.of(new ReportDocument.Section("Results", "Text")),
                List.of(series, other));
        for (var format : ReportDocument.Format.values()) doc.save(root.resolve("summary" + format.suffix));
        var html = Files.readString(root.resolve("summary.html"));
        assertEquals(2, html.split("<svg ").length - 1);
        assertEquals(1, html.split("stroke-width=").length - 1);
        assertTrue(html.contains("Łódź &lt;&amp;&gt;"));
        var md = Files.readString(root.resolve("summary.md"));
        assertTrue(md.contains("#5 | —") && md.contains("██") && md.contains("### Keys"));
        try (var pdf = org.apache.pdfbox.Loader.loadPDF(root.resolve("summary.pdf").toFile())) {
            var text = new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
            assertTrue(text.contains("Łódź <&>") && text.contains("Keys") && text.contains("#6"));
        }
    }
}
