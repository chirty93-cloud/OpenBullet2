package org.openbullet.desktop;

import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.openbullet.reporting.TrendChart;

import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

final class E2ePerformance extends VBox {
    record Sample(String phase, long millis, int expected, long cpu, long peak) {
        Sample(String phase, long millis) { this(phase, millis, 0, -1, -1); }
    }

    private final ResourceBundle texts;
    private final Label stats = new Label();
    private final HBox graphs = new HBox(8);

    E2ePerformance(ResourceBundle texts) {
        this.texts = texts;
        setId("e2ePerformance");
        stats.setWrapText(true);
        getChildren().addAll(stats, graphs);
        managedProperty().bind(visibleProperty());
        setVisible(false);
    }

    static List<TrendChart> charts(ResourceBundle texts, List<Sample> samples) {
        if (samples.isEmpty()) return List.of();
        var times = new ArrayList<TrendChart.Point>();
        var sums = new ArrayList<TrendChart.Point>();
        long total = 0;
        for (var sample : samples) {
            total += sample.millis();
            times.add(new TrendChart.Point(times.size() + 1, sample.millis()));
            sums.add(new TrendChart.Point(sums.size() + 1, total));
        }
        return List.of(new TrendChart(texts.getString("e2eDuration"), times),
                new TrendChart(texts.getString("e2eCumulative"), sums));
    }

    void show(List<Sample> samples) {
        graphs.getChildren().clear();
        setVisible(!samples.isEmpty());
        if (samples.isEmpty()) return;
        var charts = charts(texts, samples);
        var times = charts.getFirst();
        stats.setText(texts.getString("e2eStats").formatted(times.measured(), charts.getLast().maximum(),
                Math.round(times.average()), times.maximum()));
        for (var chart : charts) {
            var graph = new LineChart<Number, Number>(new NumberAxis(), new NumberAxis());
            graph.setAnimated(false);
            graph.setLegendVisible(false);
            graph.setTitle(chart.label());
            graph.setMinWidth(0);
            graph.setPrefSize(360, 185);
            HBox.setHgrow(graph, Priority.ALWAYS);
            var series = new XYChart.Series<Number, Number>();
            for (var point : chart.points()) {
                var data = new XYChart.Data<Number, Number>(point.number(), point.value());
                var sample = samples.get((int) point.number() - 1);
                data.nodeProperty().addListener((_, _, node) -> {
                    if (node != null) Tooltip.install(node, new Tooltip(sample.phase() + " · " + point.value() + " ms"));
                });
                series.getData().add(data);
            }
            graph.getData().add(series);
            graphs.getChildren().add(graph);
        }
    }
}
