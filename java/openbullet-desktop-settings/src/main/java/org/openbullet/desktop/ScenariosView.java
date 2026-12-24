package org.openbullet.desktop;

import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;
import org.openbullet.scenarios.ScenarioJson;
import org.openbullet.scenarios.ScenarioLibrary;
import org.openbullet.scenarios.ScenarioStore;
import org.openbullet.simulation.ControlScenario;
import org.openbullet.simulation.ControlScenario.Control;
import org.openbullet.simulation.ControlScenario.Health;
import org.openbullet.simulation.ControlScenario.Reading;
import org.openbullet.simulation.TimelineSimulation;

import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.stream.Collectors;

final class ScenariosView {
    private final ResourceBundle texts;
    private final ComboBox<Control> control = new ComboBox<>();
    private final TextField horizon = new TextField();
    private final TextField limit = new TextField();
    private final TextArea readings = new TextArea();
    private final Label status = new Label();
    private final Label preview = new Label();
    private final Button save = new Button();
    private boolean dirty;
    final VBox page;

    private final AvailabilityTimeline timeline;
    private final ScenarioLibrary library;
    private final ComboBox<String> saved = new ComboBox<>();
    private final TextField name = new TextField();

    ScenariosView(ResourceBundle texts, ScenarioLibrary library, ScenarioLibrary archive, Consumer<String> reveal) {
        this.library = library;
        this.texts = texts;
        control.setId("scenarioControl");
        control.getItems().setAll(Control.values());
        control.setConverter(new StringConverter<>() {
            @Override public String toString(Control item) { return item == null ? "" : text("scenario." + item); }
            @Override public Control fromString(String value) { throw new UnsupportedOperationException(); }
        });
        horizon.setId("scenarioHorizon");
        limit.setId("scenarioLimit");
        readings.setId("scenarioReadings");
        readings.setPrefRowCount(4);
        readings.setStyle("-fx-font-family: monospace;");
        status.setId("scenarioStatus");
        preview.setId("scenarioPreview");
        status.setWrapText(true);
        preview.setWrapText(true);
        preview.getStyleClass().add("heading");
        var reset = new Button(text("scenarioNew"));
        reset.setOnAction(_ -> { if (discard(reset.getScene().getWindow())) reset(); });
        var open = new Button(text("scenarioOpen"));
        open.setId("scenarioOpen");
        open.setOnAction(_ -> choose(false));
        var check = new Button(text("scenarioCheck"));
        check.setId("scenarioCheck");
        check.setOnAction(_ -> validate());
        save.setId("scenarioSave");
        save.setText(text("scenarioSave"));
        save.getStyleClass().add("accent");
        save.setOnAction(_ -> choose(true));
        var help = new Label(text("scenarioHelp"));
        help.setWrapText(true);
        help.getStyleClass().add("hint");
        var options = new FlowPane(16, 8, field("scenarioControl", control),
                field("scenarioHorizon", horizon), field("scenarioLimit", limit));
        timeline = new AvailabilityTimeline(texts, updated -> {
            setReadings(updated);
            validate();
        });
        var editor = new VBox(10, options, timeline, field("scenarioReadings", readings), help);
        editor.getStyleClass().add("card");
        var send = new Button(text("simulationPublish"));
        send.setId("simulationPublish");
        send.setOnAction(_ -> {
            var scenario = validate();
            if (scenario == null) return;
            String key = java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss-SSS", Locale.ROOT)
                    .withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.now()) + "_UTC";
            work(() -> {
                archive.add(key, scenario);
                return key;
            }, stored -> {
                status.setText(text("simulationPublished"));
                if (pageVisible()) reveal.accept(stored);
            });
        });
        page = new VBox(10, new FlowPane(10, 8, reset, open, check, save, send), libraryPane(), editor, status, preview);
        control.valueProperty().addListener((_, _, _) -> changed());
        for (var input : new TextInputControl[]{horizon, limit, readings})
            input.textProperty().addListener((_, _, _) -> changed());
        reset();
    }

    private boolean pageVisible() { return page.getScene() != null; }

    private TitledPane libraryPane() {
        saved.setId("scenarioLibraryFiles");
        saved.setAccessibleText(text("scenarioLibrary"));
        saved.setPrefWidth(200);
        name.setId("scenarioName");
        name.setPromptText(text("scenarioName"));
        name.setAccessibleText(name.getPromptText());
        var add = new Button(text("libraryAdd"));
        add.setId("libraryAdd");
        add.setOnAction(_ -> {
            String key = name.getText().strip();
            if (!ScenarioLibrary.validName(key)) {
                status.setText(text("scenarioBadName"));
                return;
            }
            var input = validate();
            if (input == null) return;
            work(() -> {
                library.add(key, input);
                return library.names();
            }, names -> {
                saved.getItems().setAll(names);
                saved.setValue(key);
                dirty = false;
                status.setText(text("libraryAdded"));
            });
        });
        var load = new Button(text("libraryLoad"));
        load.setId("libraryLoad");
        load.disableProperty().bind(saved.valueProperty().isNull());
        load.setOnAction(_ -> {
            String key = saved.getValue();
            if (discard(load.getScene().getWindow())) work(() -> library.load(key), this::apply);
        });
        var reload = new Button(text("reload"));
        reload.setOnAction(_ -> refreshLibrary());
        var panel = new TitledPane(text("scenarioLibrary"), new FlowPane(9, 8, saved, load, reload, name, add));
        panel.setId("scenarioLibrary");
        panel.setAnimated(false);
        panel.setExpanded(false);
        panel.expandedProperty().addListener((_, _, expanded) -> { if (expanded) refreshLibrary(); });
        return panel;
    }

    private void refreshLibrary() {
        work(library::names, names -> {
            saved.setValue(null);
            saved.getItems().setAll(names);
            saved.getSelectionModel().selectFirst();
            status.setText(text("libraryCount").formatted(names.size()));
        });
    }

    private void setReadings(ControlScenario scenario) {
        readings.setText(scenario.readings().stream()
                .map(row -> ScenarioJson.seconds(row.offset()) + " " + row.health()).collect(Collectors.joining("\n")));
    }

    private String text(String key) { return texts.getString(key); }

    private VBox field(String key, javafx.scene.Node input) {
        var label = new Label(text(key));
        label.setLabelFor(input);
        return new VBox(5, label, input);
    }

    private void changed() {
        dirty = true;
        timeline.show(null);
        preview.setText("");
        status.setText(text("scenarioDraft"));
    }

    boolean discard(javafx.stage.Window owner) {
        if (page.isDisabled()) return false;
        if (!dirty) return true;
        var dialog = new Alert(Alert.AlertType.CONFIRMATION, text("scenarioDiscard"), ButtonType.YES, ButtonType.NO);
        dialog.initOwner(owner);
        return dialog.showAndWait().orElse(ButtonType.NO) == ButtonType.YES;
    }

    private void reset() {
        control.setValue(Control.AUDIT_LOGGING);
        horizon.setText("600");
        limit.setText("120");
        readings.setText("0 AVAILABLE\n180 UNAVAILABLE\n300 AVAILABLE");
        validate();
        dirty = false;
    }

    void saveAs() { save.fire(); }

    ControlScenario validate() {
        int line = 0;
        preview.setText("");
        try {
            var duration = ScenarioJson.seconds(horizon.getText().strip());
            var allowed = ScenarioJson.seconds(limit.getText().strip());
            if (duration.isZero()) throw new IllegalArgumentException();
            var values = new ArrayList<Reading>();
            for (var raw : readings.getText().lines().toList()) {
                line++;
                if (raw.isBlank()) continue;
                var parts = raw.strip().split("\\s+", 2);
                if (parts.length != 2 || values.size() == ScenarioJson.MAX_READINGS) throw new IllegalArgumentException();
                var offset = ScenarioJson.seconds(parts[0]);
                if (offset.compareTo(duration) >= 0 || !values.isEmpty() && offset.compareTo(values.getLast().offset()) <= 0)
                    throw new IllegalArgumentException();
                values.add(new Reading(offset, Health.valueOf(parts[1])));
            }
            var scenario = new ControlScenario(control.getValue(), duration, allowed, values);
            timeline.show(scenario);
            var result = new TimelineSimulation().evaluate(scenario);
            status.setText(text("scenarioValid").formatted(values.size()));
            preview.setText(text("scenarioResult").formatted(text("scenario." + result.verdict()),
                    ScenarioJson.seconds(result.available()), ScenarioJson.seconds(result.unavailable()),
                    ScenarioJson.seconds(result.unknown()), ScenarioJson.seconds(result.longestInterruption())));
            return scenario;
        } catch (IllegalArgumentException invalid) {
            status.setText(line == 0 ? text("scenarioBadTime") : text("scenarioBadLine").formatted(line));
            return null;
        }
    }

    private void choose(boolean writing) {
        if (page.isDisabled() || writing && validate() == null) return;
        var chooser = new FileChooser();
        chooser.setTitle(text(writing ? "scenarioSave" : "scenarioOpen"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        var owner = page.getScene().getWindow();
        var file = writing ? chooser.showSaveDialog(owner) : chooser.showOpenDialog(owner);
        if (file == null) return;
        var path = file.toPath();
        if (writing) {
            if (!file.getName().toLowerCase(Locale.ROOT).endsWith(".json"))
                path = path.resolveSibling(file.getName() + ".json");
            save(path);
        } else if (discard(owner)) open(path);
    }

    void open(Path path) {
        work(() -> ScenarioStore.read(path), this::apply);
    }

    private void apply(ScenarioJson.Document document) {
        var scenario = document.scenario();
        control.setValue(scenario.control());
        horizon.setText(ScenarioJson.seconds(scenario.horizon()));
        limit.setText(ScenarioJson.seconds(scenario.allowedInterruption()));
        setReadings(scenario);
        validate();
        dirty = false;
        status.setText(text("scenarioLoaded").formatted(document.version(), ScenarioJson.VERSION));
    }

    void save(Path path) {
        var scenario = validate();
        if (scenario == null) return;
        work(() -> {
            ScenarioStore.saveAs(path, scenario);
            return ScenarioJson.VERSION;
        }, version -> {
            dirty = false;
            status.setText(text("scenarioSaved").formatted(version));
        });
    }

    private <T> void work(Callable<T> job, Consumer<T> done) {
        if (page.isDisabled()) return;
        var task = new Task<T>() {
            @Override protected T call() throws Exception { return job.call(); }
        };
        page.setDisable(true);
        status.setText(text("scenarioBusy"));
        task.setOnSucceeded(_ -> {
            page.setDisable(false);
            done.accept(task.getValue());
        });
        task.setOnFailed(_ -> {
            page.setDisable(false);
            status.setText(text(switch (task.getException()) {
                case ScenarioJson.UnsupportedVersion ignored -> "scenarioUnsupported";
                case FileAlreadyExistsException ignored -> "scenarioExists";
                default -> "scenarioFailed";
            }));
        });
        Thread.startVirtualThread(task);
    }
}
