package org.openbullet.reporting;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Locale;

/** Immutable report. Each section contains a heading and plain Markdown body. */
public record ReportDocument(String title, List<Section> sections, List<TrendChart> charts) {
    public ReportDocument(String title, List<Section> sections) {
        this(title, sections, List.of());
    }

    public ReportDocument {
        sections = List.copyOf(sections);
        charts = List.copyOf(charts);
        if (charts.size() > 2) throw new IllegalArgumentException("Too many charts");
        if (title.isBlank() || sections.isEmpty()) throw new IllegalArgumentException("Empty report");
    }

    public record Section(String title, String body) {
        public Section {
            if (title.isBlank() || title.lines().count() != 1 || body == null)
                throw new IllegalArgumentException("Invalid section");
        }

        public String markdown() {
            return "## " + title + (body.isEmpty() ? "" : "\n" + body);
        }
    }

    public String markdown() {
        var blocks = new java.util.ArrayList<String>();
        sections.forEach(section -> blocks.add(section.markdown()));
        charts.forEach(chart -> blocks.add(chart.markdown()));
        return String.join("\n\n", blocks);
    }

    public enum Format {
        MARKDOWN(".md"), HTML(".html"), PDF(".pdf");

        public final String suffix;
        Format(String suffix) { this.suffix = suffix; }

        public static Format of(Path target) {
            String name = target.getFileName() == null ? "" : target.getFileName().toString().toLowerCase(Locale.ROOT);
            for (var format : values()) if (name.endsWith(format.suffix)) return format;
            throw new IllegalArgumentException("Unsupported export extension");
        }
    }

    public void save(Path target) throws IOException {
        byte[] content = switch (Format.of(target)) {
            case MARKDOWN -> (markdown() + "\n").getBytes(StandardCharsets.UTF_8);
            case HTML -> html().getBytes(StandardCharsets.UTF_8);
            case PDF -> ReportPdf.render(this);
        };
        Files.write(target, content, StandardOpenOption.CREATE_NEW);
    }

    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private String html() {
        var result = new StringBuilder("""
                <!doctype html>
                <html lang="en"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'">
                <title>%s</title>
                <style>
                body{max-width:52rem;margin:auto;padding:2rem;color:#203548;font:16px/1.6 system-ui,sans-serif}
                h1{font-size:1.55rem}h2{border-top:1px solid #bdd4dc;padding-top:1rem;color:#006964}
                h2,h3{break-after:avoid}p{white-space:pre-wrap;overflow-wrap:anywhere;margin:.45rem 0}
                </style></head><body><h1>%s</h1>
                """.formatted(escape(title()), escape(title())));
        for (int i = 0; i < charts.size(); i++) {
            var chart = charts.get(i);
            result.append("<h2>").append(escape(chart.label())).append("</h2>")
                    .append(chart.svg(i == 0 ? "#00766d" : "#8052ae"));
        }
        for (var entry : sections) {
            result.append("<section><h2>").append(escape(entry.title())).append("</h2>\n");
            entry.body().lines().forEach(line -> {
                if (line.startsWith("###")) {
                    result.append("<h3>").append(escape(line.replaceFirst("^#+ *", ""))).append("</h3>\n");
                } else if (!line.isBlank()) {
                    result.append("<p>").append(escape(line)).append("</p>\n");
                }
            });
            result.append("</section>\n");
        }
        return result.append("</body></html>\n").toString();
    }
}
