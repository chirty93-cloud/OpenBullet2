package org.openbullet.desktop;

import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.openbullet.reporting.ReportDocument;
import org.openbullet.scenarios.ScenarioLibrary;
import org.openbullet.scenarios.ScenarioTimeline;
import org.openbullet.simulation.ControlScenario;
import org.openbullet.simulation.TimelineSimulation;

import java.util.List;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

import static org.openbullet.scenarios.ScenarioJson.seconds;

/** Synthetic inputs live outside the checksummed database history. */
final class SimulationReports extends TitledPane {
    private final ScenarioLibrary library;
    private final ResourceBundle texts;
    private final ComboBox<String> files = new ComboBox<>();
    private final TextArea preview = new TextArea();
    private final Label status = new Label();
    private final Button refresh = new Button();
    private Task<?> running;
    private String pending;
    final ReportActions actions;

    SimulationReports(ResourceBundle texts, ScenarioLibrary library) {
        this.library = library;
        this.texts = texts;
        actions = new ReportActions(texts, "simulationExport");
        setText(text("simulationReports"));
        setId("simulationReports");
        setAnimated(false);
        setExpanded(false);
        files.setId("simulationFiles");
        files.setAccessibleText(getText());
        files.setPrefWidth(350);
        files.setOnAction(_ -> {
            if (running == null && files.getValue() != null) load(files.getValue());
        });
        refresh.setText(text("reload"));
        refresh.setId("simulationRefresh");
        refresh.setOnAction(_ -> load(files.getValue()));
        preview.setId("simulationPreview");
        preview.setEditable(false);
        preview.setWrapText(true);
        preview.setPrefRowCount(8);
        status.setWrapText(true);
        setContent(new VBox(10, new FlowPane(10, 8, files, refresh), status, preview, actions));
        expandedProperty().addListener((_, _, expanded) -> {
            if (expanded) {
                load(pending);
                pending = null;
            }
            else clear();
        });
    }

    private String text(String key) { return texts.getString(key); }

    void reveal(String name) {
        if (isExpanded()) load(name);
        else {
            pending = name;
            setExpanded(true);
        }
    }

    private void clear() {
        if (running != null) running.cancel();
        running = null;
        preview.clear();
        actions.update(null, null);
    }

    private record Selection(List<String> names, String name, ControlScenario scenario) {}

    private void load(String requested) {
        clear();
        refresh.setDisable(true);
        files.setDisable(true);
        status.setText(text("scenarioBusy"));
        var task = new Task<Selection>() {
            @Override protected Selection call() throws Exception {
                var names = library.names().reversed();
                var name = requested != null && names.contains(requested) ? requested
                        : names.isEmpty() ? null : names.getFirst();
                if (name == null) return new Selection(names, null, null);
                try {
                    return new Selection(names, name, library.load(name).scenario());
                } catch (java.io.IOException invalid) {
                    return new Selection(names, name, null);
                }
            }
        };
        running = task;
        task.setOnSucceeded(_ -> {
            if (running != task) return;
            var selection = task.getValue();
            files.getItems().setAll(selection.names());
            files.setValue(selection.name());
            if (selection.scenario() != null) display(selection.name(), selection.scenario());
            else status.setText(text(selection.name() == null ? "simulationEmpty" : "scenarioFailed"));
            finish();
        });
        task.setOnFailed(_ -> {
            if (running != task) return;
            files.getItems().clear();
            status.setText(text("scenarioFailed"));
            finish();
        });
        Thread.startVirtualThread(task);
    }

    private void finish() {
        running = null;
        files.setDisable(files.getItems().isEmpty());
        refresh.setDisable(false);
    }

    private void display(String name, ControlScenario scenario) {
        var result = new TimelineSimulation().evaluate(scenario);
        var title = text("simulationReports") + " · " + text("scenario." + scenario.control());
        String summary = text("scenario." + result.verdict()) + "\n"
                + text("scenarioHorizon") + ": " + seconds(scenario.horizon()) + "\n"
                + text("scenarioLimit") + ": " + seconds(result.allowedInterruption()) + "\n"
                + text("scenarioResult").formatted(text("simulationTimes"), seconds(result.available()),
                seconds(result.unavailable()), seconds(result.unknown()), seconds(result.longestInterruption()));
        String intervals = ScenarioTimeline.segments(scenario).stream().map(span -> seconds(span.start()) + "–"
                + seconds(span.end()) + " s · " + text("state." + span.health())).collect(Collectors.joining("\n"));
        var report = new ReportDocument(title, List.of(new ReportDocument.Section(title, summary),
                new ReportDocument.Section(text("scenarioReadings"), intervals)));
        preview.setText(report.markdown());
        preview.positionCaret(0);
        actions.update(report, "Simulation-" + name);
        status.setText(text("simulationNotice"));
    }
}
