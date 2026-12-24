package org.openbullet.desktop;

import javafx.application.Application;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Stage;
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

    public static void main(String[] args) { Application.launch(Window.class, args); }

    public static final class Window extends Application {
        @Override public void start(Stage stage) {
            var args = getParameters().getUnnamed();
            var directory = Path.of(args.isEmpty() ? "UserData" : args.getFirst());
            var view = new View(new Appearance(directory), Locale.getDefault());
            stage.setScene(view.scene);
            stage.setTitle(view.text("title"));
            stage.setMinWidth(560);
            stage.setMinHeight(440);
            stage.show();
        }
    }

    static final class View {
        final Scene scene;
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

        View(Appearance model, Locale locale) {
            this.model = model;
            messages = ResourceBundle.getBundle("desktop", locale,
                    ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
            var reload = new Button(text("reload"));
            reload.setId("reload");
            var general = new GeneralEditor(model.service(), messages);
            var appearanceTab = new ToggleButton(text("appearance"));
            var generalTab = new ToggleButton(text("general"));
            appearanceTab.setId("appearanceTab");
            generalTab.setId("generalTab");
            var tabs = new ToggleGroup();
            tabs.getToggles().addAll(appearanceTab, generalTab);
            appearanceTab.setSelected(true);
            reload.setOnAction(e -> {
                if (generalTab.isSelected()) general.reload();
                else refresh();
            });
            var header = new HBox(14, label("◈", "brand-icon"), label(text("title"), "title"), appearanceTab, generalTab, spacer(), reload);
            header.setAlignment(Pos.CENTER_LEFT);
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
            controls = new VBox(14, label(text("theme"), "heading"), themes, overlay, note,
                    new Separator(), label(text("editor"), "heading"), info, wrap, save);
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
            var body = new VBox(20, header, appearance);
            body.getStyleClass().add("page");
            var scroll = new ScrollPane(body);
            scroll.setFitToWidth(true);
            scroll.setPannable(true);
            tabs.selectedToggleProperty().addListener((o, previous, selected) -> {
                if (selected == null) {
                    tabs.selectToggle(previous);
                    return;
                }
                body.getChildren().set(1, selected == generalTab ? general.page : appearance);
                scroll.setVvalue(0);
            });
            scene = new Scene(scroll, 1040, 650);
            scene.getStylesheets().add(DesktopSettings.class.getResource("/desktop.css").toExternalForm());
            scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F5), reload::fire);
            scene.getAccelerators().put(new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN), () -> {
                if (generalTab.isSelected()) general.save.fire();
                else save.fire();
            });
            refresh();
        }

        private String text(String key) { return messages.getString(key); }

        private void refresh() {
            loading = true;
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
            try {
                model.save(current, selectedName(), wrap.isSelected());
                refresh();
                if (current != null) status.setText(text("saved"));
            } catch (IOException | IllegalArgumentException failure) {
                status.setText(text("failed"));
            }
        }

        private String selectedName() { return themes.getValue() == null ? current.theme() : themes.getValue(); }

        private void render() {
            if (current == null) return;
            overlay.setDisable(themes.getValue() == null);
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
            boolean changed = !current.theme().equals(selectedName()) || wrap.isSelected() != current.desktop().wordWrap();
            save.setDisable(!changed);
            status.setText(palette.invalid().isEmpty() ? text(changed ? "changed" : "shortcuts")
                    : text("fallback") + " " + String.join(", ", palette.invalid()));
            var c = palette.colors();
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
                var hex = value.endsWith("FF") ? value.substring(0, 7) : value;
                var chip = new HBox(6, dot(value), label(hex, "hex"));
                chip.getStyleClass().add("chip");
                chip.setPrefWidth(99);
                chip.setAlignment(Pos.CENTER_LEFT);
                chip.setAccessibleText(key + " " + hex);
                Tooltip.install(chip, new Tooltip(key));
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
