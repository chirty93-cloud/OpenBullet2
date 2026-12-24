package org.openbullet.reporting;

import java.util.List;
import java.util.Locale;

/** Equal spacing in archive order. Null is a missing measurement, never zero. */
public final class TrendChart {
    public record Point(long number, Long value) {}

    private final String label;
    private final List<Point> points;
    private final long maximum;
    private final double average;
    private final long measured;

    public TrendChart(String label, List<Point> points) {
        this.label = label;
        this.points = List.copyOf(points);
        if (points.isEmpty()) throw new IllegalArgumentException("Empty chart");
        long count = 0, max = 0;
        double total = 0;
        for (var point : points) {
            if (point.value == null) continue;
            if (point.value < 0) throw new IllegalArgumentException("Negative measurement");
            count++;
            total += point.value;
            max = Math.max(max, point.value);
        }
        maximum = max;
        measured = count;
        average = count == 0 ? 0 : total / count;
    }

    public String label() { return label; }
    public List<Point> points() { return points; }
    public long maximum() { return maximum; }
    public long measured() { return measured; }
    public double average() { return average; }
    public double x(int index) { return points.size() == 1 ? .5 : index / (points.size() - 1.0); }
    public double height(int index) { return points.get(index).value / (double) Math.max(1, maximum); }

    String markdown() {
        var result = new StringBuilder("### ").append(label).append("\n\n```\n");
        for (int i = 0; i < points.size(); i++) {
            var point = points.get(i);
            result.append('#').append(point.number).append(" | ");
            if (point.value == null) result.append("—");
            else result.append("█".repeat((int) Math.round(24 * height(i)))).append(' ').append(point.value);
            result.append('\n');
        }
        return result.append("```").toString();
    }

    String svg(String color) {
        var svg = new StringBuilder("""
                <svg viewBox="0 0 720 130" role="img" aria-label="%s" style="width:100%%">
                <path d="M56 12H694 M56 98H694" stroke="#bfd3db"/>
                <g font-size="13" fill="#334d60"><text x="4" y="17">%s</text>
                <text x="4" y="102">0</text><text x="50" y="121">#%d</text>
                """.formatted(ReportDocument.escape(label), maximum == 0 ? "" : maximum, points.getFirst().number));
        if (points.size() > 1) svg.append("<text x=\"700\" y=\"121\" text-anchor=\"end\">#")
                .append(points.getLast().number).append("</text>");
        svg.append("</g><g stroke=\"").append(color).append("\" fill=\"").append(color).append("\">");
        double lastY = 0, lastX = 0;
        boolean connected = false;
        for (int i = 0; i < points.size(); i++) {
            var point = points.get(i);
            double x = 56 + 638 * x(i);
            if (point.value == null) {
                connected = false;
                svg.append("<text stroke=\"none\" y=\"60\" x=\"").append(x).append("\">—</text>");
                continue;
            }
            double y = 98 - 86 * height(i);
            if (connected) svg.append(String.format(Locale.ROOT,
                    "<path d=\"M%.2f %.2fL%.2f %.2f\" stroke-width=\"2\"/>", lastX, lastY, x, y));
            svg.append(String.format(Locale.ROOT,
                    "<circle cx=\"%.2f\" cy=\"%.2f\" r=\"3\"><title>#%d · %d</title></circle>",
                    x, y, point.number, point.value));
            connected = true;
            lastX = x;
            lastY = y;
        }
        return svg.append("</g></svg>").toString();
    }
}
