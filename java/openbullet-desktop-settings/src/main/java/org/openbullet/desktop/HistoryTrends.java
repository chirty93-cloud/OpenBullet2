package org.openbullet.desktop;

import javafx.geometry.Insets;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.openbullet.reporting.ReportDocument;
import org.openbullet.reporting.ReportHistory.Measurement;
import org.openbullet.reporting.TrendChart;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Shared selection for both plots and the history list. */
final class HistoryTrends extends VBox {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
            .withZone(ZoneOffset.UTC);
    private final ResourceBundle texts;
    private final Label totals = new Label();
    private final Plot ids, keys;
    final ReportActions actions;

    HistoryTrends(ResourceBundle texts, Consumer<Measurement> select) {
        super(8);
        this.texts = texts;
        actions = new ReportActions(texts, "reportsSummaryExport");
        totals.setId("reportsTotals");
        totals.setWrapText(true);
        ids = new Plot("reportsIds", Color.web("#00766d"), select);
        keys = new Plot("reportsKeys", Color.web("#8052ae"), select);
        var plots = new HBox(10, ids, keys);
        HBox.setHgrow(ids, Priority.ALWAYS);
        HBox.setHgrow(keys, Priority.ALWAYS);
        getChildren().addAll(totals, plots, actions);
        managedProperty().bind(visibleProperty());
        update(List.of());
    }

    private String text(String key) { return texts.getString(key); }

    void select(Measurement row) {
        ids.highlight(row);
        keys.highlight(row);
    }

    void update(List<Measurement> newestFirst) {
        var rows = List.copyOf(newestFirst.reversed());
        setVisible(!rows.isEmpty());
        if (rows.isEmpty()) {
            totals.setText("");
            ids.show(null, rows);
            keys.show(null, rows);
            actions.update(null, null);
            return;
        }
        var invalid = new TrendChart(text("invalidIds"), rows.stream().map(row ->
                new TrendChart.Point(row.number(), row.counts() == null ? null : row.counts().invalidIds())).toList());
        var violations = new TrendChart(text("foreignKeys"), rows.stream().map(row ->
                new TrendChart.Point(row.number(), row.counts() == null ? null : row.counts().foreignKeyViolations())).toList());
        long passed = rows.stream().filter(Measurement::valid).count();
        long regressions = rows.stream().filter(row -> row.trend().equals("regression")).count();
        var summary = text("reportsStatistics").formatted(rows.size(), passed, rows.size() - passed,
                regressions, rows.size() - invalid.measured());
        totals.setText(summary);
        ids.show(invalid, rows);
        keys.show(violations, rows);
        String title = text("reportsSummary") + " | " + rows.getFirst().host();
        String details = rows.stream().map(row -> "#" + row.number() + "  " + DATE.format(row.recordedAt())
                + "  " + text(row.valid() ? "reports.passed" : "reports.failed") + "  "
                + text("reports." + row.trend()) + "  ·  " + counts(row)).collect(Collectors.joining("\n"));
        var sections = List.of(new ReportDocument.Section(title, summary + "\n" + caption(invalid) + "\n" + caption(violations)),
                new ReportDocument.Section(text("reportsObservations"), text("reportsOrder") + "\n" + details));
        actions.update(new ReportDocument(title, sections, List.of(invalid, violations)),
                "OpenBullet-summary-" + rows.getFirst().number() + "-" + rows.getLast().number());
    }

    private String counts(Measurement row) {
        return row.counts() == null ? "—" : row.counts().invalidIds() + " / " + row.counts().foreignKeyViolations();
    }

    private String caption(TrendChart chart) {
        return chart.label() + " · " + (chart.measured() == 0 ? text("reportsNoCounts")
                : String.format(texts.getLocale(), text("reportsAverage"), chart.average(), chart.maximum()));
    }

    private final class Plot extends VBox {
        private final Label label = new Label();
        private final Canvas canvas = new Canvas(0, 115);
        private final Tooltip tooltip = new Tooltip();
        private final Color color;
        private List<Measurement> rows = List.of();
        private TrendChart chart;
        private int selected = -1;
        private static final double PAD = 25;

        Plot(String id, Color color, Consumer<Measurement> select) {
            super(4);
            this.color = color;
            label.setWrapText(true);
            setPadding(new Insets(6));
            setMinWidth(180);
            setPrefWidth(320);
            var frame = new StackPane(canvas);
            canvas.setId(id);
            canvas.widthProperty().bind(frame.widthProperty());
            canvas.widthProperty().addListener(_ -> draw());
            canvas.setCursor(javafx.scene.Cursor.HAND);
            Tooltip.install(canvas, tooltip);
            canvas.setOnMouseMoved(event -> {
                if (rows.isEmpty()) return;
                var row = rows.get(index(event.getX()));
                tooltip.setText("#" + row.number() + " · " + DATE.format(row.recordedAt()) + " UTC\n"
                        + chart.label() + ": " + (row.counts() == null ? "—" : chart.points().get(index(event.getX())).value()));
            });
            canvas.setOnMouseClicked(event -> {
                if (!rows.isEmpty()) select.accept(rows.get(index(event.getX())));
            });
            getChildren().addAll(label, frame);
        }

        private int index(double x) {
            double ratio = (x - PAD) / Math.max(1, canvas.getWidth() - 2 * PAD);
            return Math.clamp((int) Math.round(ratio * (rows.size() - 1)), 0, rows.size() - 1);
        }

        void show(TrendChart chart, List<Measurement> rows) {
            this.chart = chart;
            this.rows = rows;
            selected = -1;
            label.setText(chart == null ? "" : caption(chart));
            draw();
        }

        void highlight(Measurement row) {
            selected = row == null ? -1 : rows.indexOf(row);
            draw();
        }

        private void draw() {
            var g = canvas.getGraphicsContext2D();
            double width = canvas.getWidth();
            g.clearRect(0, 0, width, 115);
            if (chart == null || width < 2 * PAD) return;
            g.setFill(Color.web("#f4f8fa"));
            g.fillRoundRect(0, 0, width, 115, 10, 10);
            g.setFill(Color.web("#334d60"));
            g.fillText("#" + rows.getFirst().number(), 9, 108);
            if (rows.size() > 1) {
                g.setTextAlign(javafx.scene.text.TextAlignment.RIGHT);
                g.fillText("#" + rows.getLast().number(), width - 9, 108);
                g.setTextAlign(javafx.scene.text.TextAlignment.LEFT);
            }
            g.setStroke(Color.web("#c8d9e2"));
            g.setLineWidth(1);
            for (int y : new int[]{14, 50, 86}) g.strokeLine(PAD, y, width - PAD, y);
            g.setStroke(color);
            g.setFill(color);
            g.setLineWidth(2);
            double lastX = -1, lastY = 0;
            for (int i = 0; i < rows.size(); i++) {
                double x = PAD + chart.x(i) * (width - 2 * PAD);
                if (i == selected) g.strokeLine(x, 6, x, 93);
                if (rows.get(i).counts() == null) {
                    g.fillText("—", x - 5, 54);
                    lastX = -1;
                    continue;
                }
                double y = 86 - chart.height(i) * 72;
                if (lastX >= 0) g.strokeLine(lastX, lastY, x, y);
                double radius = selected == i ? 5 : 3;
                g.fillOval(x - radius, y - radius, radius * 2, radius * 2);
                lastX = x;
                lastY = y;
            }
        }
    }
}
