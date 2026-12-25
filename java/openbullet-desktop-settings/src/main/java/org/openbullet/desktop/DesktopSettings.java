package org.openbullet.desktop;

import javafx.application.Application;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Stage;
import javafx.stage.FileChooser;
import java.util.Map;
import java.util.TreeMap;
import org.openbullet.settings.ThemeStore;
import org.openbullet.settings.UiSettings;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

/** Non-Application entry point for the packaged classpath launcher. */
public final class DesktopSettings {
    private DesktopSettings() {}

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("--verify-bundle")) {
            BundleCheck.run(Path.of(args[1]));
            return;
        }
        Application.launch(Window.class, args);
    }

    static Path dataDirectory(List<String> args, boolean installed, String home, Map<String, String> env) {
        if (!args.isEmpty()) return Path.of(args.getFirst());
        if (!installed) return Path.of("UserData");
        boolean windows = java.io.File.separatorChar == '\\';
        String configured = env.get(windows ? "LOCALAPPDATA" : "XDG_DATA_HOME");
        Path base = configured == null || configured.isBlank() ? null : Path.of(configured);
        if (base == null || !base.isAbsolute()) {
            base = windows ? Path.of(home, "AppData", "Local") : Path.of(home, ".local", "share");
        }
        return base.resolve(windows ? "OpenBulletDesktopData" : "OpenBulletDesktop").resolve("UserData");
    }

    public static final class Window extends Application {
        @Override public void start(Stage stage) {
            var args = getParameters().getUnnamed();
            var updates = new UpdateDialog(stage, ResourceBundle.getBundle("desktop"));
            if (updates.start(args)) return;
            View view;
            try {
                var directory = dataDirectory(args, System.getProperty("jpackage.app-path") != null,
                        System.getProperty("user.home"), System.getenv());
                view = new View(new Appearance(directory), Locale.getDefault(), uri -> getHostServices().showDocument(uri));
            } catch (RuntimeException invalid) {
                var messages = ResourceBundle.getBundle("desktop");
                new Alert(Alert.AlertType.ERROR, messages.getString("startupError")).showAndWait();
                javafx.application.Platform.exit();
                return;
            }
            var thread = Thread.currentThread();
            var previous = thread.getUncaughtExceptionHandler();
            thread.setUncaughtExceptionHandler((source, failure) -> {
                if (failure instanceof RuntimeException) view.shell.errors.report(failure);
                else previous.uncaughtException(source, failure);
            });
            stage.setOnCloseRequest(event -> {
                if (!view.scenarios.discard(stage)) event.consume();
                else if (view.diagnostics.monitor.running()) {
                    event.consume();
                    view.diagnostics.monitor.stopAndClose(stage::close);
                }
            });
            stage.setOnHidden(event -> {
                view.diagnostics.monitor.schedule.shutdown();
                thread.setUncaughtExceptionHandler(previous);
                view.shell.close();
            });
            stage.setScene(view.scene);
            stage.setTitle("OpenBullet · " + view.text("windowTitle"));
            stage.setMinWidth(760);
            stage.setMinHeight(440);
            stage.show();
            String current = System.getProperty("jpackage.app-version");
            if (current != null) Thread.startVirtualThread(() -> {
                try {
                    var model = view.model;
                    var channel = model.hasDocument() ? model.service().load().localPreferences().updateChannel()
                            : org.openbullet.settings.UpdateChannel.RELEASE;
                    var latest = DesktopUpdates.check(current, channel, DesktopUpdates::fetch);
                    latest.ifPresent(version -> javafx.application.Platform.runLater(() -> {
                        if (stage.isShowing()) view.shell.updateNotice(version,
                                () -> updates.download(current, version));
                    }));
                } catch (IOException | RuntimeException unavailable) {
                    javafx.application.Platform.runLater(() -> {
                        if (stage.isShowing()) view.shell.updateUnavailable();
                    });
                }
            });
        }
    }

    static final class View {
        final Scene scene;
        final DesktopShell shell;
        final DiagnosticsView diagnostics;
        final ReportsView reports;
        final ScenariosView scenarios;
        private final Appearance model;
        private final ResourceBundle messages;
        private final ComboBox<String> themes = new ComboBox<>();
        private final CheckBox wrap = new CheckBox();
        private final CheckBox overlay = new CheckBox();
        private final Label status = new Label();
        private final Label note = new Label();
        private final Label info = new Label();
        private final Button save = new Button();
        private final VBox sample = new VBox(14);
        private final FlowPane swatches = new FlowPane(8, 8);
        private final VBox controls;
        private UiSettings current;
        private boolean loading;
        private final Map<String, String> edits = new TreeMap<>();
        private Map<String, String> visible = Map.of();
        private final Button export = new Button();
        private final Button applyPalette = new Button();

        View(Appearance model, Locale locale) {
            this(model, locale, ignored -> {});
        }

        View(Appearance model, Locale locale, java.util.function.Consumer<String> open) {
            this.model = model;
            messages = ResourceBundle.getBundle("desktop", locale,
                    ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
            shell = new DesktopShell(messages);
            scene = shell.scene;
            var general = new GeneralEditor(model.service(), messages, shell.errors);
            var history = new HistoryEditor(model.service(), messages, shell.errors, fields -> stage(fields, general));
            diagnostics = new DiagnosticsView(model, messages, shell.errors);
            themes.setId("themes");
            themes.setMaxWidth(Double.MAX_VALUE);
            themes.setAccessibleText(text("theme"));
            themes.setOnAction(e -> { if (!loading) { overlay.setSelected(true); render(); } });
            wrap.setText(text("wrap"));
            wrap.setId("wrap");
            wrap.setOnAction(e -> render());
            overlay.setText(text("overlay"));
            overlay.setOnAction(e -> render());
            save.setText(text("save"));
            save.setId("save");
            save.getStyleClass().add("accent");
            save.setMaxWidth(Double.MAX_VALUE);
            save.setOnAction(e -> commit());
            for (var item : List.of(info, note, status)) {
                item.setWrapText(true);
                item.getStyleClass().add("hint");
            }
            var upload = new Button(text("import"));
            upload.setId("importTheme");
            upload.setOnAction(e -> transfer(true));
            export.setId("exportTheme");
            export.setText(text("export"));
            export.setOnAction(e -> transfer(false));
            applyPalette.setText(text("applyPalette"));
            applyPalette.setMaxWidth(Double.MAX_VALUE);
            applyPalette.setId("applyPalette");
            applyPalette.setOnAction(e -> {
                visible.forEach(this::editColor);
                overlay.setSelected(false);
                render();
            });
            var restore = new Button(text("loadBackup"));
            restore.setId("restoreDesktop");
            restore.setMaxWidth(Double.MAX_VALUE);
            restore.setOnAction(e -> restoreDesktop());
            controls = new VBox(12, label(text("theme"), "heading"), themes,
                    new FlowPane(8, 8, upload, export), overlay, note, applyPalette,
                    new Separator(), label(text("editor"), "heading"), info, wrap, save, restore);
            controls.getStyleClass().add("card");
            controls.setPrefWidth(286);
            controls.setMinWidth(270);
            sample.setId("sample");
            sample.getStyleClass().add("sample");
            swatches.setId("colors");
            var right = new VBox(14, label(text("preview"), "heading"), sample,
                    label(text("palette"), "heading"), swatches);
            right.getStyleClass().add("card");
            right.setMinWidth(390);
            HBox.setHgrow(right, Priority.ALWAYS);
            var columns = new HBox(18, controls, right);
            var appearance = new VBox(20, columns, status);
            Runnable idle = () -> {};
            shell.group("title");
            shell.register(new DesktopShell.Page("appearance", appearance, idle, idle, this::refresh, save::fire));
            shell.register(new DesktopShell.Page("general", general.page, idle, idle, general::reload, general.save::fire));
            shell.register(new DesktopShell.Page("history", history.page, history::lock, history::lock, history::lock, idle));
            shell.group("system");
            shell.register(new DesktopShell.Page("diagnostics", diagnostics.page, diagnostics::refresh,
                    diagnostics::leave, diagnostics::refresh, idle));
            var updates = new UpdateHistoryView(new UpdateArchive(DesktopInstaller.ROOT), messages);
            shell.register(new DesktopShell.Page("updates", updates.page, updates::refresh, idle, updates::refresh, idle));
            var about = new AboutView(messages, shell.errors, open);
            shell.register(new DesktopShell.Page("about", about.page, idle, idle, idle, idle));
            var releases = new ReleaseNotesView(messages);
            shell.register(new DesktopShell.Page("releases", releases.page, releases::enter, idle, releases::refresh, idle));
            var archive = new org.openbullet.scenarios.ScenarioLibrary(model.simulationReports());
            var library = new org.openbullet.scenarios.ScenarioLibrary(model.scenarios());
            reports = new ReportsView(messages, archive, library);
            shell.register(new DesktopShell.Page("reports", reports.page, reports::refresh, reports::leave, reports::refresh, idle));
            scenarios = new ScenariosView(messages, library,
                    archive, name -> {
                        shell.navigate("reports");
                        reports.simulations.reveal(name);
                    });
            shell.register(new DesktopShell.Page("scenarios", scenarios.page, idle, idle, scenarios::validate, scenarios::saveAs));
            refresh();
        }

        private String text(String key) { return messages.getString(key); }

        private void refresh() {
            loading = true;
            edits.clear();
            try {
                current = model.load();
                controls.setDisable(false);
                var desktop = current.desktop();
                info.setText(desktop.monacoTheme() + "   ·   " + text("opacity") + " " + java.text.NumberFormat.getInstance(messages.getLocale()).format(desktop.backgroundOpacity()) + "%");
                wrap.setSelected(desktop.wordWrap());
                themes.getItems().clear();
                try {
                    themes.getItems().setAll(model.names());
                    var state = model.selection(current);
                    themes.setValue(state == ThemeStore.Selection.PRESENT ? current.theme() : null);
                    themes.setPromptText(text(state.name()));
                } catch (IOException | IllegalArgumentException invalid) {
                    themes.setValue(null);
                    themes.setPromptText(text("unavailable"));
                }
                themes.setDisable(themes.getItems().isEmpty());
                overlay.setSelected(true);
                render();
            } catch (IOException | IllegalArgumentException invalid) {
                current = null;
                themes.getItems().clear();
                themes.setValue(null);
                info.setText("");
                note.setText("");
                wrap.setSelected(false);
                controls.setDisable(true);
                sample.getChildren().clear();
                swatches.getChildren().clear();
                status.setText(text("invalid"));
            } finally {
                loading = false;
            }
        }

        private void commit() {
            if (current == null || save.isDisabled()) return;
            shell.errors.clear();
            try {
                boolean previewCss = overlay.isSelected() && edits.isEmpty();
                if (!HistoryEditor.save(model.service(), save, messages,
                        password -> model.save(current, selectedName(), wrap.isSelected(), edits, password))) return;
                refresh();
                overlay.setSelected(previewCss);
                render();
                if (current != null) status.setText(text("saved"));
            } catch (IOException | IllegalArgumentException failure) {
                shell.errors.message("failed");
            }
        }

        private void transfer(boolean importing) {
            shell.errors.clear();
            var chooser = new FileChooser();
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSS", "*.css"));
            var owner = scene.getWindow();
            if (!importing) chooser.setInitialFileName("Palette.css");
            var file = importing ? chooser.showOpenDialog(owner) : chooser.showSaveDialog(owner);
            if (file == null) return;
            try {
                if (importing) {
                    var name = model.importTheme(file.toPath());
                    loading = true;
                    themes.getItems().setAll(model.names());
                    themes.setDisable(false);
                    themes.setValue(name);
                    overlay.setSelected(true);
                    render();
                } else {
                    Appearance.exportTheme(file.toPath(), visible);
                }
                status.setText(text(importing ? "imported" : "exported"));
            } catch (IOException | IllegalArgumentException | UnsupportedOperationException failure) {
                shell.errors.message("transferError");
            } finally {
                loading = false;
            }
        }

        private void stage(Map<String, String> fields, GeneralEditor general) throws IOException {
            if (current == null || !current.desktop().equals(model.load().desktop())) throw new IOException("Stale view");
            String theme = fields.get("Theme");
            if (theme != null && !"Default".equals(theme) && !themes.getItems().contains(theme))
                throw new IOException("Missing theme");
            var colors = new TreeMap<String, String>();
            fields.forEach((key, raw) -> {
                if (current.desktop().colors().containsKey(key)) colors.put(key, Appearance.color(raw));
            });
            general.stage(fields);
            if (theme == null && colors.isEmpty() && !fields.containsKey("WordWrap")) return;
            loading = true;
            try {
                if (theme != null) themes.setValue(theme);
                if (fields.containsKey("WordWrap")) wrap.setSelected(Boolean.parseBoolean(fields.get("WordWrap")));
                colors.forEach(this::editColor);
                overlay.setSelected(false);
                render();
            } finally {
                loading = false;
            }
        }

        private void restoreDesktop() {
            shell.errors.clear();
            try {
                var saved = model.service().savedDesktop();
                if (!saved.theme().equals(current.theme()) && !"Default".equals(saved.theme()) && !themes.getItems().contains(saved.theme())) {
                    status.setText(text("unavailable"));
                    return;
                }
                var restored = new TreeMap<String, String>();
                saved.colors().forEach((key, raw) -> {
                    if (!raw.equals(current.desktop().colors().get(key))) restored.put(key, Appearance.color(raw));
                });
                loading = true;
                themes.setValue(themes.getItems().contains(saved.theme()) || "Default".equals(saved.theme()) ? saved.theme() : null);
                wrap.setSelected(saved.wordWrap());
                overlay.setSelected(false);
                edits.clear();
                edits.putAll(restored);
                render();
                status.setText(text("loadedBackup"));
            } catch (IOException | IllegalArgumentException failure) {
                shell.errors.message("backupError");
            } finally {
                loading = false;
            }
        }

        private String selectedName() { return themes.getValue() == null ? current.theme() : themes.getValue(); }

        private void editColor(String key, String rgba) {
            edits.put(key, rgba);
            try {
                if (rgba.equals(Appearance.color(current.desktop().colors().get(key)))) edits.remove(key);
            } catch (IllegalArgumentException invalid) {
                // A valid new selection can repair a malformed local color.
            }
        }

        private void render() {
            if (current == null) return;
            overlay.setDisable(themes.getValue() == null);
            export.setDisable(true);
            applyPalette.setDisable(true);
            save.setDisable(true);
            String name = overlay.isSelected() ? themes.getValue() : null;
            Appearance.Palette palette;
            try {
                palette = model.palette(current, name);
            } catch (IOException | IllegalArgumentException error) {
                sample.getChildren().clear();
                swatches.getChildren().clear();
                note.setText(text("unavailable"));
                status.setText(text("failed"));
                return;
            }
            note.setText(name == null ? text("local") : text("overrides") + " " + palette.overrides());
            export.setDisable(false);
            applyPalette.setDisable(palette.overrides() == 0);
            boolean changed = !edits.isEmpty() || !current.theme().equals(selectedName()) || wrap.isSelected() != current.desktop().wordWrap();
            save.setDisable(!changed);
            var invalid = palette.invalid().stream().filter(key -> !edits.containsKey(key)).toList();
            status.setText(invalid.isEmpty() ? text(changed ? "changed" : "shortcuts")
                    : text("fallback") + " " + String.join(", ", invalid));
            var c = new TreeMap<>(palette.colors());
            c.putAll(edits);
            visible = Map.copyOf(c);
            var bar = new HBox(6, dot("#ff826e"), dot("#ffcb66"), dot("#52d6a0"), spacer(),
                    tile(text("example"), c.get("BackgroundSecondary"), c.get("ForegroundMain")));
            bar.setAlignment(Pos.CENTER_LEFT);
            var line = tile(text("line"), c.get("BackgroundInput"), c.get("ForegroundInput"));
            line.setWrapText(wrap.isSelected());
            line.setMinWidth(0);
            line.setMaxWidth(Double.MAX_VALUE);
            var actions = new FlowPane(9, 8);
            for (var key : List.of("Primary", "Success", "Warning", "Danger")) {
                actions.getChildren().add(tile(text(key), c.get(key + "Button"), c.get("ForegroundButton")));
            }
            sample.setStyle("-fx-background-color:" + c.get("BackgroundMain"));
            sample.getChildren().setAll(bar, line, actions);
            swatches.getChildren().clear();
            for (var key : c.keySet().stream().sorted().toList()) {
                var value = c.get(key);
                var chip = new ColorPicker(Color.web(value));
                chip.setId("color" + key);
                chip.setPrefWidth(139);
                chip.setAccessibleText(key + " " + value);
                chip.setTooltip(new Tooltip(key + "  " + value));
                chip.setOnAction(e -> {
                    editColor(key, Appearance.hex(chip.getValue()));
                    overlay.setSelected(false);
                    render();
                });
                swatches.getChildren().add(chip);
            }
        }

        private static Label label(String value, String style) {
            var label = new Label(value);
            label.getStyleClass().add(style);
            return label;
        }

        private static Label tile(String value, String background, String foreground) {
            var result = label(value, "tile");
            result.setStyle("-fx-background-color:" + background + "; -fx-text-fill:" + foreground);
            return result;
        }

        private static Region spacer() {
            var space = new Region();
            HBox.setHgrow(space, Priority.ALWAYS);
            return space;
        }

        private static Circle dot(String color) { return new Circle(7, Color.web(color)); }
    }
}
