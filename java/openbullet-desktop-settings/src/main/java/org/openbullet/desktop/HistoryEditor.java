package org.openbullet.desktop;

import javafx.concurrent.Task;
import javafx.stage.FileChooser;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.openbullet.settings.OpenBulletSettingsService;
import org.openbullet.settings.PreferenceHistory;
import org.openbullet.settings.UpdateChannel;

import java.io.IOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class HistoryEditor {
    interface StageFields { void accept(Map<String, String> fields) throws IOException; }

    private record Choice(String label, Map<String, String> fields) {
        @Override public String toString() { return label; }
    }

    private final OpenBulletSettingsService service;
    private final ResourceBundle messages;
    private final DesktopErrors errors;
    private final PasswordField password = new PasswordField();
    private final PasswordField repeat = new PasswordField();
    private final Spinner<Integer> keep = new Spinner<>(PreferenceHistory.MIN_KEEP,
            PreferenceHistory.MAX_KEEP, PreferenceHistory.DEFAULT_KEEP);
    private final ComboBox<Choice> source = new ComboBox<>();
    private final ComboBox<Choice> baseline = new ComboBox<>();
    private final VBox rows = new VBox(10);
    private final Label status = new Label();
    private final Button open = new Button();
    private final Button checkpoint = new Button();
    private final Button rotate = new Button();
    private final Button export = new Button();
    private final Button apply = new Button();
    private final Map<String, String> selected = new TreeMap<>();
    private final VBox comparison;
    private final Label hint = new Label();
    private int generation;
    private boolean busy;
    final VBox page;

    HistoryEditor(OpenBulletSettingsService service, ResourceBundle messages, DesktopErrors errors, StageFields stage) {
        this.service = service;
        this.messages = messages;
        this.errors = errors;
        password.setId("historyPassword");
        password.setPromptText(text("password"));
        password.setAccessibleText(text("password"));
        repeat.setId("repeatPassword");
        repeat.setPromptText(text("repeat"));
        repeat.setAccessibleText(text("repeat"));
        repeat.managedProperty().bind(repeat.visibleProperty());
        keep.setId("retention");
        keep.setPrefWidth(90);
        open.setId("unlock");
        open.setText(text("unlock"));
        open.managedProperty().bind(open.visibleProperty());
        open.setOnAction(e -> run(false));
        checkpoint.setId("checkpoint");
        checkpoint.setText(text("checkpoint"));
        checkpoint.getStyleClass().add("accent");
        checkpoint.setOnAction(e -> run(true));
        var lock = new Button(text("lock"));
        lock.setOnAction(e -> lock());
        var actions = new FlowPane(10, 10, new Label(text("keep")), keep, open, checkpoint, lock);
        rotate.setId("changePassword");
        rotate.setText(text("changePassword"));
        rotate.setOnAction(e -> changePassword());
        export.setId("exportArchive");
        export.setText(text("exportArchive"));
        export.setOnAction(e -> transfer(false));
        var upload = new Button(text("importArchive"));
        upload.setId("importArchive");
        upload.setOnAction(e -> transfer(true));
        var transfers = new FlowPane(10, 10, rotate, export, upload);
        var title = new Label(text("historyTitle"));
        title.getStyleClass().add("heading");
        var auth = new VBox(12, title, hint, new FlowPane(10, 10, password, repeat), actions, transfers);
        auth.getStyleClass().add("card");
        status.setId("historyStatus");
        for (var label : List.of(hint, status)) {
            label.setWrapText(true);
            label.getStyleClass().add("hint");
        }
        source.setId("source");
        baseline.setId("baseline");
        source.setOnAction(e -> compare());
        baseline.setOnAction(e -> compare());
        var choices = new FlowPane(10, 10, new Label(text("source")), source, new Label(text("baseline")), baseline);
        apply.setId("stage");
        apply.setText(text("stage"));
        apply.getStyleClass().add("accent");
        apply.setOnAction(e -> {
            try {
                if (!baseline.getValue().fields().equals(PreferenceHistory.fields(service.load().uiSettings())))
                    throw new IOException("Stale comparison");
                stage.accept(Map.copyOf(selected));
                lock();
                status.setText(text("staged"));
            } catch (IOException | IllegalArgumentException error) {
                errors.message("stageError");
            }
        });
        comparison = new VBox(16, choices, rows, apply);
        comparison.getStyleClass().add("card");
        comparison.managedProperty().bind(comparison.visibleProperty());
        page = new VBox(12, auth, status, comparison);
        lock();
    }

    private String text(String key) { return messages.getString(key); }

    void lock() {
        generation++;
        password.clear();
        repeat.clear();
        source.getItems().clear();
        baseline.getItems().clear();
        source.setValue(null);
        baseline.setValue(null);
        selected.clear();
        rows.getChildren().clear();
        comparison.setVisible(false);
        var exists = service.history().exists();
        open.setVisible(exists);
        rotate.setDisable(!exists);
        export.setDisable(!exists);
        repeat.setVisible(!exists);
        checkpoint.setDisable(exists);
        keep.setDisable(exists);
        hint.setText(text(exists ? "existingHint" : "firstHint"));
        status.setText("");
    }

    private void run(boolean write) {
        if (busy) return;
        boolean initial = repeat.isVisible();
        if (password.getText().isBlank() || (initial && !password.getText().equals(repeat.getText()))) {
            status.setText(text("mismatch"));
            return;
        }
        if (write && !initial && keep.getValue() < source.getItems().size()) {
            var confirm = new Alert(Alert.AlertType.CONFIRMATION, text("prune"), ButtonType.OK, ButtonType.CANCEL);
            confirm.initOwner(page.getScene().getWindow());
            if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        }
        int limit = keep.getValue();
        execute((history, secret, unused) -> write ? history.checkpoint(secret, limit) : history.read(secret),
                null, null);
    }

    private char[] askPassword(boolean changing) {
        var dialog = new Dialog<ButtonType>();
        dialog.initOwner(page.getScene().getWindow());
        dialog.setTitle(text(changing ? "changePassword" : "importArchive"));
        var hint = new Label(text(changing ? "newPassword" : "mergeWarning"));
        hint.setWrapText(true);
        hint.setMaxWidth(420);
        var input = new PasswordField();
        input.setId("archiveSecret");
        input.setPromptText(text(changing ? "newPassword" : "importPassword"));
        var confirmation = new PasswordField();
        confirmation.setId("archiveRepeat");
        confirmation.setPromptText(text("repeat"));
        var content = new VBox(12, hint, input);
        if (changing) content.getChildren().add(confirmation);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.setOnShown(e -> input.requestFocus());
        try {
            if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return null;
            if (input.getText().isBlank() || changing && (!input.getText().equals(confirmation.getText())
                    || input.getText().equals(password.getText()))) {
                status.setText(text(changing ? "newMismatch" : "mismatch"));
                return null;
            }
            return input.getText().toCharArray();
        } finally {
            input.clear();
            confirmation.clear();
        }
    }

    private void changePassword() {
        if (password.getText().isBlank()) {
            status.setText(text("password"));
            return;
        }
        var replacement = askPassword(true);
        if (replacement != null) execute(PreferenceHistory::changePassword, replacement, "changedPassword");
    }

    private void transfer(boolean importing) {
        if (password.getText().isBlank()) {
            status.setText(text(importing && repeat.isVisible() ? "importPassword" : "password"));
            return;
        }
        var chooser = new FileChooser();
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("OBH (*.enc)", "*.enc"));
        if (!importing) chooser.setInitialFileName("Preferences.enc");
        var owner = page.getScene().getWindow();
        var file = importing ? chooser.showOpenDialog(owner) : chooser.showSaveDialog(owner);
        if (file == null) return;
        if (!importing) {
            execute((h, secret, unused) -> h.exportArchive(file.toPath(), secret), null, "archiveExported");
        } else if (repeat.isVisible()) {
            execute((h, secret, unused) -> h.importArchive(file.toPath(), secret, null), null, "archiveImported");
        } else {
            var external = askPassword(false);
            if (external != null) execute((h, secret, other) -> h.importArchive(file.toPath(), other, secret),
                    external, "archiveImported");
        }
    }

    private interface Operation {
        PreferenceHistory.History run(PreferenceHistory history, char[] secret, char[] other) throws Exception;
    }

    private void execute(Operation action, char[] other, String success) {
        errors.clear();
        boolean initial = repeat.isVisible();
        char[] secret = password.getText().toCharArray();
        password.clear();
        repeat.clear();
        int request = ++generation;
        busy = true;
        page.setDisable(true);
        status.setText(text("working"));
        var task = new Task<PreferenceHistory.History>() {
            @Override protected PreferenceHistory.History call() throws Exception {
                try {
                    var history = service.history();
                    if (initial == history.exists()) throw new IOException("History changed");
                    return action.run(history, secret, other);
                } finally {
                    Arrays.fill(secret, '\0');
                    if (other != null) Arrays.fill(other, '\0');
                }
            }
        };
        task.setOnSucceeded(e -> finish(request, task.getValue(), success));
        task.setOnFailed(e -> finish(request, null, null));
        Thread.startVirtualThread(task);
    }

    private void finish(int request, PreferenceHistory.History history, String success) {
        busy = false;
        page.setDisable(false);
        if (request != generation) {
            lock();
            return;
        }
        lock();
        if (history == null) {
            errors.message("historyError");
            return;
        }
        try {
            display(history);
            if (success != null) status.setText(text(success) + "  " + status.getText());
        } catch (IOException | IllegalArgumentException error) {
            status.setText(text("invalid"));
        }
    }

    void display(PreferenceHistory.History history) throws IOException {
        var current = new Choice(text("disk"), PreferenceHistory.fields(service.load().uiSettings()));
        keep.setDisable(false);
        keep.getValueFactory().setValue(history.keep());
        checkpoint.setDisable(false);
        var format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
        var versions = history.versions().stream().map(v ->
                new Choice("#" + v.number() + "  ·  " + format.format(v.created()), v.fields())).toList();
        source.getItems().setAll(versions);
        baseline.getItems().setAll(current);
        baseline.getItems().addAll(versions);
        baseline.setValue(current);
        source.setValue(versions.getFirst());
        comparison.setVisible(true);
        compare();
    }

    private String fieldLabel(String key) {
        return switch (key) {
            case "Culture" -> text("culture");
            case "Theme" -> text("theme");
            case "WordWrap" -> text("wrap");
            case "UpdateChannel" -> text("channel");
            case "WarnConfigNotSaved" -> text("warnUnsaved");
            case "WarnDangerousConfig" -> text("warnDangerous");
            default -> key;
        };
    }

    private String displayValue(String key, String value) {
        return switch (key) {
            case "WordWrap", "WarnConfigNotSaved", "WarnDangerousConfig" ->
                    text(Boolean.parseBoolean(value) ? "yes" : "no");
            case "UpdateChannel" -> text(UpdateChannel.fromCode(Integer.parseInt(value)).name()) + " (" + value + ")";
            default -> value;
        };
    }

    private void compare() {
        rows.getChildren().clear();
        selected.clear();
        apply.setDisable(true);
        var from = source.getValue();
        var to = baseline.getValue();
        if (from == null || to == null) return;
        boolean disk = baseline.getSelectionModel().getSelectedIndex() == 0;
        for (var key : new TreeSet<>(from.fields().keySet())) {
            String value = from.fields().get(key);
            String current = to.fields().get(key);
            if (value.equals(current)) continue;
            var check = new CheckBox(fieldLabel(key));
            check.setId("select" + key);
            check.setDisable(!disk);
            check.setPrefWidth(350);
            check.setWrapText(true);
            check.setOnAction(e -> {
                if (check.isSelected()) selected.put(key, value);
                else selected.remove(key);
                apply.setDisable(selected.isEmpty());
            });
            var change = new Label(displayValue(key, current) + "   →   " + displayValue(key, value));
            change.setWrapText(true);
            var row = new HBox(14, check, change);
            row.setAlignment(Pos.CENTER_LEFT);
            rows.getChildren().add(row);
        }
        status.setText(text(rows.getChildren().isEmpty() ? "same" : disk ? "choose" : "compareOnly"));
    }

    @FunctionalInterface interface Save { void accept(char[] password) throws IOException; }

    static boolean save(OpenBulletSettingsService service, Button owner, ResourceBundle messages, Save save)
            throws IOException {
        if (!service.history().exists()) {
            save.accept(null);
            return true;
        }
        var dialog = new Dialog<ButtonType>();
        dialog.initOwner(owner.getScene().getWindow());
        dialog.setTitle(messages.getString("historyTitle"));
        dialog.setHeaderText(messages.getString("password"));
        var input = new PasswordField();
        input.setId("savePassword");
        dialog.getDialogPane().setContent(input);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.setOnShown(e -> input.requestFocus());
        char[] secret = null;
        try {
            if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return false;
            secret = input.getText().toCharArray();
            save.accept(secret);
            return true;
        } finally {
            input.clear();
            if (secret != null) Arrays.fill(secret, '\0');
        }
    }
}
