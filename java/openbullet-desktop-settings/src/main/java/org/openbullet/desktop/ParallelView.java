package org.openbullet.desktop;

import javafx.concurrent.Task;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.openbullet.reporting.ReportDocument;
import org.openbullet.scenarios.ScenarioLibrary;
import org.openbullet.scenarios.ScenarioTimeline;
import org.openbullet.simulation.ControlScenario;
import org.openbullet.simulation.ParallelSimulation;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

import static org.openbullet.desktop.AvailabilityTimeline.magnitude;
import static org.openbullet.scenarios.ScenarioJson.seconds;
import static org.openbullet.simulation.ParallelSimulation.percent;

final class ParallelView extends TitledPane {
    private record Source(ScenarioLibrary library, String name, String label) {
        @Override public String toString() { return label; }
    }

    private final ResourceBundle texts;
    private final List<ComboBox<Source>> choices = new ArrayList<>();
    private final VBox output = new VBox(8);
    private final Label status = new Label();
    private final ReportActions actions;
    private final Button compare = new Button();

    ParallelView(ResourceBundle texts, ScenarioLibrary library, ScenarioLibrary archive) {
        this.texts = texts;
        actions = new ReportActions(texts, "parallelExport");
        setText(text("parallelTitle"));
        setId("parallelPanel");
        setExpanded(false);
        setAnimated(false);
        var inputs = new FlowPane(8, 8);
        for (int i = 1; i <= 4; i++) {
            var box = new ComboBox<Source>();
            box.setId("parallel" + i);
            box.setPrefWidth(310);
            box.setAccessibleText(text("parallelTrack").formatted(i));
            box.valueProperty().addListener((_, _, _) -> clear());
            choices.add(box);
            inputs.getChildren().add(new HBox(6, new Label(Integer.toString(i)), box));
        }
        var reload = new Button(text("reload"));
        reload.setOnAction(_ -> refresh(library, archive));
        compare.setId("parallelCompare");
        compare.setText(text("parallelCompare"));
        compare.setOnAction(_ -> run());
        status.setId("parallelStatus");
        status.setWrapText(true);
        var help = new Label(text("parallelHelp"));
        help.setWrapText(true);
        setContent(new VBox(10, help, inputs, new FlowPane(8, 8, compare, reload), status, output, actions));
        expandedProperty().addListener((_, _, expanded) -> {
            if (expanded) refresh(library, archive);
        });
    }

    private String text(String key) { return texts.getString(key); }

    private void clear() {
        output.getChildren().clear();
        actions.update(null, null);
        status.setText("");
    }

    private void refresh(ScenarioLibrary library, ScenarioLibrary archive) {
        work(() -> {
            var items = new ArrayList<Source>();
            items.add(new Source(null, "", "—"));
            for (var name : library.names()) items.add(new Source(library, name, text("parallelLibrary") + name));
            for (var name : archive.names().reversed()) items.add(new Source(archive, name, text("parallelReport") + name));
            return items;
        }, items -> {
            for (var box : choices) {
                var old = box.getValue();
                box.getItems().setAll(items);
                box.setValue(items.contains(old) ? old : items.getFirst());
            }
            if (items.size() < 3) status.setText(text("parallelSelect"));
        });
    }

    private void run() {
        clear();
        var selected = choices.stream().map(ComboBox::getValue)
                .filter(s -> s != null && s.library() != null).toList();
        if (selected.size() < 2 || selected.stream().distinct().count() != selected.size()) {
            status.setText(text("parallelSelect"));
            return;
        }
        work(() -> {
            var inputs = new ArrayList<ControlScenario>();
            for (var source : selected) inputs.add(source.library().load(source.name()).scenario());
            return ParallelSimulation.evaluate(inputs);
        }, summary -> display(selected, summary));
    }

    private <T> void work(Callable<T> job, Consumer<T> done) {
        clear();
        setDisable(true);
        status.setText(text("scenarioBusy"));
        var task = new Task<T>() {
            @Override protected T call() throws Exception { return job.call(); }
        };
        task.setOnSucceeded(_ -> {
            status.setText("");
            setDisable(false);
            done.accept(task.getValue());
        });
        task.setOnFailed(_ -> {
            setDisable(false);
            status.setText(text("scenarioFailed"));
        });
        Thread.startVirtualThread(task);
    }

    private String share(Duration time, Duration horizon) {
        return seconds(time) + " s (" + percent(time, horizon).orElseThrow().toPlainString() + "%)";
    }

    private void display(List<Source> selected, ParallelSimulation.Summary summary) {
        var end = summary.horizon();
        String total = text("parallelTotal").formatted(seconds(end), share(summary.allAvailable(), end),
                share(summary.anyUnavailable(), end), share(summary.unresolved(), end));
        status.setText(total);
        output.getChildren().add(AvailabilityTimeline.legend(texts));
        var sections = new ArrayList<ReportDocument.Section>();
        sections.add(new ReportDocument.Section(text("parallelTitle"), total + "\n" + text("parallelHelp")));
        for (int i = 0; i < selected.size(); i++) {
            var track = summary.tracks().get(i);
            var result = track.result();
            var diff = track.comparison();
            String title = selected.get(i).label() + " · " + text("scenario." + result.control())
                    + (i == 0 ? text("parallelBase") : "");
            String body = text("parallelStats").formatted(share(result.available(), end),
                    share(result.unavailable(), end), share(result.unknown(), end), seconds(result.longestInterruption()));
            if (i > 0) body += "\n" + text("parallelDiff").formatted(seconds(diff.observed()),
                    seconds(diff.gain()), seconds(diff.loss()),
                    diff.deltaPoints().map(d -> d.toPlainString() + text("parallelUnit")).orElse("—"));
            sections.add(new ReportDocument.Section(title, body));
            var heading = new Label(title);
            heading.setWrapText(true);
            heading.setStyle("-fx-font-weight: bold;");
            var detail = new Label(body);
            detail.setWrapText(true);
            output.getChildren().addAll(heading, plot(track.window()), detail);
        }
        actions.update(new ReportDocument(text("parallelTitle"), sections), "Availability");
    }

    private StackPane plot(ControlScenario window) {
        var spans = ScenarioTimeline.segments(window);
        var canvas = new Canvas(0, 21);
        var frame = new StackPane(canvas);
        frame.setMinWidth(0);
        canvas.widthProperty().bind(frame.widthProperty());
        double end = magnitude(window.horizon());
        canvas.widthProperty().addListener(_ -> {
            var g = canvas.getGraphicsContext2D();
            double width = canvas.getWidth();
            g.clearRect(0, 0, width, canvas.getHeight());
            for (var span : spans) {
                g.setFill(AvailabilityTimeline.color(span.health()));
                double start = width * magnitude(span.start()) / end;
                g.fillRect(start, 0, width * magnitude(span.end()) / end - start, canvas.getHeight());
            }
        });
        var tip = new Tooltip();
        Tooltip.install(canvas, tip);
        canvas.setOnMouseMoved(event -> {
            for (var span : spans) {
                if (event.getX() < canvas.getWidth() * magnitude(span.end()) / end) {
                    tip.setText(seconds(span.start()) + "–" + seconds(span.end()) + " s · " + text("state." + span.health()));
                    break;
                }
            }
        });
        return frame;
    }
}
