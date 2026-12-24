package org.openbullet.info;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class ReleasePdf {
    private static final float MARGIN = 44;
    private static final float WIDTH = PDRectangle.A4.getWidth() - 2 * MARGIN;
    private record Line(String text, int size) {}

    static byte[] render(ReleaseExport report) throws IOException {
        try (var doc = new PDDocument();
             var input = ReleasePdf.class.getResourceAsStream("LiberationSans-Regular.ttf")) {
            if (input == null) throw new IOException("Missing report font");
            var font = PDType0Font.load(doc, input);
            doc.getDocumentInformation().setTitle(report.title());
            var lines = new ArrayList<Line>();
            for (var entry : report.entries()) {
                lines.add(new Line(entry.title(), 17));
                for (String line : entry.markdown().lines().skip(1).toList()) {
                    if (line.isBlank()) continue;
                    boolean heading = line.startsWith("###");
                    wrap(lines, font, line.replaceFirst("^#{3,} *", "").replace("\t", "    "), heading ? 13 : 10);
                }
            }
            int next = 0;
            while (next < lines.size()) {
                var page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (var stream = new PDPageContentStream(doc, page)) {
                    draw(stream, font, new Line(report.title() + "     /     " + doc.getNumberOfPages(), 9), 800);
                    float y = 772;
                    while (next < lines.size()) {
                        var line = lines.get(next);
                        boolean heading = line.size > 10;
                        if (y < MARGIN + (heading ? 42 : 0)) break;
                        if (heading) y -= 10;
                        draw(stream, font, line, y);
                        y -= line.size + 5;
                        next++;
                    }
                }
            }
            var buffer = new ByteArrayOutputStream();
            doc.save(buffer);
            return buffer.toByteArray();
        } catch (IllegalArgumentException unsupported) {
            throw new IOException("Cannot encode report text", unsupported);
        }
    }

    private static void wrap(List<Line> lines, PDType0Font font, String text, int size) throws IOException {
        for (int start = 0; start < text.length();) {
            float width = 0;
            int end = start, space = -1;
            while (end < text.length()) {
                int after = end + Character.charCount(text.codePointAt(end));
                width += font.getStringWidth(text.substring(end, after)) * size / 1000;
                if (width > WIDTH && end > start) break;
                end = after;
                if (text.charAt(end - 1) == ' ') space = end;
            }
            if (end < text.length() && space > start) end = space;
            lines.add(new Line(text.substring(start, end).stripTrailing(), size));
            start = end;
        }
    }

    private static void draw(PDPageContentStream stream, PDType0Font font, Line line, float y) throws IOException {
        stream.beginText();
        stream.setFont(font, line.size);
        stream.setNonStrokingColor(line.size > 10 ? new java.awt.Color(0, 105, 100) : new java.awt.Color(32, 53, 72));
        stream.newLineAtOffset(MARGIN, y);
        stream.showText(line.text);
        stream.endText();
    }
}
