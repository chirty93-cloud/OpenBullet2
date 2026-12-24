package org.openbullet.desktop;

import javafx.scene.canvas.Canvas;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;
import javafx.util.StringConverter;
import org.openbullet.scenarios.ScenarioJson;
import org.openbullet.scenarios.ScenarioTimeline;
import org.openbullet.scenarios.ScenarioTimeline.Segment;
import org.openbullet.simulation.ControlScenario;
import org.openbullet.simulation.ControlScenario.Health;
import org.openbullet.simulation.ControlScenario.Reading;

import java.time.Duration;
import java.util.ResourceBundle;
import java.util.function.Consumer;

import static org.openbullet.scenarios.ScenarioJson.seconds;

/** Time-proportional chart. Only display coordinates are rounded to doubles. */
final class AvailabilityTimeline extends VBox {
    private final ResourceBundle texts;
    private final Canvas plot = new Canvas(0, 62);
    private final ComboBox<Segment> spans = new ComboBox<>();
    private final TextField offset = new TextField();
    private final ComboBox<Health> health = new ComboBox<>();
    private final Label detail = new Label();
    private final Button replace = new Button(), remove = new Button();
    private final Consumer<ControlScenario> commit;
    private ControlScenario scenario;

    AvailabilityTimeline(ResourceBundle texts, Consumer<ControlScenario> commit) {
        super(7);
        this.texts = texts;
        this.commit = commit;
        var frame = new StackPane(plot);
        frame.setMinWidth(0);
        plot.setId("availabilityPlot");
        plot.widthProperty().bind(frame.widthProperty());
        plot.widthProperty().addListener(_ -> draw());
        plot.setCursor(javafx.scene.Cursor.HAND);
        var tip = new Tooltip();
        Tooltip.install(plot, tip);
        plot.setOnMouseMoved(e -> {
            if (scenario != null) tip.setText(describe(at(e.getX())));
        });
        plot.setOnMouseClicked(e -> {
            if (scenario != null) spans.getSelectionModel().select(at(e.getX()));
        });
        spans.setId("scenarioSegment");
        spans.setAccessibleText(text("segment"));
        spans.setPrefWidth(218);
        spans.setConverter(new StringConverter<>() {
            @Override public String toString(Segment item) { return item == null ? "" : describe(item); }
            @Override public Segment fromString(String value) { throw new UnsupportedOperationException(); }
        });
        spans.valueProperty().addListener((_, _, _) -> selected());
        offset.setId("segmentTime");
        offset.setAccessibleText(text("segmentTime"));
        offset.setPrefColumnCount(7);
        health.setId("segmentHealth");
        health.setAccessibleText(text("segmentState"));
        health.getItems().setAll(Health.values());
        health.setConverter(new StringConverter<>() {
            @Override public String toString(Health value) { return value == null ? "" : text("state." + value); }
            @Override public Health fromString(String value) { throw new UnsupportedOperationException(); }
        });
        var add = new Button(text("segmentAdd"));
        add.setId("segmentAdd");
        add.setOnAction(_ -> edit(-1));
        replace.setText(text("segmentApply"));
        replace.setId("segmentApply");
        replace.setOnAction(_ -> edit(spans.getValue().readingIndex()));
        remove.setText(text("segmentRemove"));
        remove.setId("segmentRemove");
        remove.setOnAction(_ -> commit.accept(ScenarioTimeline.remove(scenario, spans.getValue().readingIndex())));
        detail.setId("segmentDetail");
        detail.setWrapText(true);
        getChildren().addAll(legend(texts), frame, new FlowPane(8, 8, spans, new Label(text("segmentTime")),
                offset, health, add, replace, remove), detail);
    }

    static FlowPane legend(ResourceBundle texts) {
        var legend = new FlowPane(14, 6);
        for (var state : Health.values()) {
            var label = new Label(texts.getString("state." + state), new javafx.scene.shape.Circle(5, color(state)));
            legend.getChildren().add(label);
        }
        return legend;
    }

    private String text(String key) { return texts.getString(key); }

    void show(ControlScenario value) {
        scenario = value;
        setDisable(value == null);
        spans.setValue(null);
        spans.getItems().clear();
        if (value != null) {
            spans.getItems().setAll(ScenarioTimeline.segments(value));
            spans.getSelectionModel().selectFirst();
        }
        selected();
    }

    private void selected() {
        var span = spans.getValue();
        replace.setDisable(span == null || span.readingIndex() < 0);
        remove.setDisable(replace.isDisabled());
        if (span == null) {
            offset.clear();
            health.setValue(null);
            detail.setText("");
        } else {
            offset.setText(seconds(span.start()));
            health.setValue(span.health());
            detail.setText(text("segmentDuration").formatted(seconds(span.end().minus(span.start()))));
        }
        draw();
    }

    private void edit(int index) {
        try {
            var time = ScenarioJson.seconds(offset.getText().strip());
            var updated = ScenarioTimeline.edit(scenario, index, new Reading(time, health.getValue()));
            commit.accept(updated);
            spans.getItems().stream().filter(span -> span.start().equals(time)).findFirst()
                    .ifPresent(spans.getSelectionModel()::select);
        } catch (IllegalArgumentException invalid) {
            detail.setText(text("segmentInvalid"));
        }
    }

    private String describe(Segment span) {
        return seconds(span.start()) + "–" + seconds(span.end()) + " s · " + text("state." + span.health());
    }

    static Color color(Health state) {
        return Color.web(switch (state) {
            case AVAILABLE -> "#00766d";
            case UNAVAILABLE -> "#b64741";
            case UNKNOWN -> "#656d88";
        });
    }

    static double magnitude(Duration time) {
        return time.getSeconds() + time.getNano() / 1e9;
    }

    private double x(Duration time) {
        return plot.getWidth() * (magnitude(time) / magnitude(scenario.horizon()));
    }

    private Segment at(double position) {
        for (var span : spans.getItems()) if (position < x(span.end())) return span;
        return spans.getItems().getLast();
    }

    private void draw() {
        var g = plot.getGraphicsContext2D();
        double width = plot.getWidth();
        g.clearRect(0, 0, width, plot.getHeight());
        if (scenario == null || width < 1) return;
        g.setTextAlign(TextAlignment.CENTER);
        for (var span : spans.getItems()) {
            double left = x(span.start()), size = x(span.end()) - left;
            g.setFill(color(span.health()));
            g.fillRect(left, 4, size > 3 ? size - 1 : size, 32);
            if (size > 115) {
                g.setFill(Color.WHITE);
                g.fillText(text("state." + span.health()), left + size / 2, 25, size - 8);
            }
        }
        var span = spans.getValue();
        if (span != null) {
            g.setLineWidth(2);
            g.setStroke(Color.web("#18244c"));
            g.strokeRect(x(span.start()) + 1, 2, Math.max(1, x(span.end()) - x(span.start()) - 3), 36);
        }
        g.setFill(Color.web("#36435d"));
        g.setTextAlign(TextAlignment.LEFT);
        g.fillText("0 s", 0, 55);
        g.setTextAlign(TextAlignment.RIGHT);
        g.fillText(seconds(scenario.horizon()) + " s", width, 55);
    }
}
