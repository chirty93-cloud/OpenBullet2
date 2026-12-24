package org.openbullet.desktop;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.openbullet.settings.OpenBulletSettingsService;
import org.openbullet.settings.SettingsMigration;
import org.openbullet.settings.SettingsMigration.LocalPreferences;
import org.openbullet.settings.UpdateChannel;

import java.io.IOException;
import java.util.IllformedLocaleException;
import java.util.Locale;
import java.util.ResourceBundle;

final class GeneralEditor {
    private static final LocalPreferences DEFAULTS =
            SettingsMigration.prepare("{\"GeneralSettings\":{}}").localPreferences();

    private record Channel(int code, String label) {
        @Override public String toString() { return label; }
    }

    private final OpenBulletSettingsService service;
    private final ResourceBundle messages;
    private final DesktopErrors errors;
    private final TextField culture = new TextField();
    private final ComboBox<Channel> channel = new ComboBox<>();
    private final CheckBox unsaved = new CheckBox();
    private final CheckBox dangerous = new CheckBox();
    private final Label validation = new Label();
    private final Label status = new Label();
    private final VBox form;
    final Button save = new Button();
    final VBox page;
    private LocalPreferences original;

    GeneralEditor(OpenBulletSettingsService service, ResourceBundle messages, DesktopErrors errors) {
        this.service = service;
        this.messages = messages;
        this.errors = errors;
        culture.setId("culture");
        culture.setPromptText("pl-PL");
        channel.setId("channel");
        channel.setMaxWidth(Double.MAX_VALUE);
        unsaved.setId("warnUnsaved");
        unsaved.setText(text("warnUnsaved"));
        dangerous.setId("warnDangerous");
        dangerous.setText(text("warnDangerous"));
        validation.setId("validation");
        validation.getStyleClass().add("error");
        validation.managedProperty().bind(validation.visibleProperty());
        status.setId("generalStatus");
        var hint = new Label(text("cultureHint"));
        var scope = new Label(text("scope"));
        for (var label : new Label[]{hint, scope, status}) {
            label.getStyleClass().add("hint");
            label.setWrapText(true);
        }
        validation.setWrapText(true);
        var defaults = new Button(text("defaults"));
        defaults.setId("defaults");
        defaults.setOnAction(e -> populate(DEFAULTS));
        save.setId("saveGeneral");
        save.setText(text("save"));
        save.getStyleClass().add("accent");
        save.setOnAction(e -> commit());
        var backup = new Button(text("createBackup"));
        backup.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> service.history().exists(), backup.sceneProperty()));
        backup.setId("createBackup");
        backup.setOnAction(e -> {
            var confirm = new Alert(Alert.AlertType.CONFIRMATION, text("replaceBackup"), ButtonType.OK, ButtonType.CANCEL);
            confirm.initOwner(backup.getScene().getWindow());
            if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
            try {
                service.createPreferencesBackup();
                status.setText(text("createdBackup"));
            } catch (IOException | IllegalArgumentException failure) {
                errors.message("backupError");
            }
        });
        var restore = new Button(text("loadBackup"));
        restore.setId("restoreGeneral");
        restore.setOnAction(e -> {
            try {
                var saved = service.savedPreferences();
                if (saved.updateChannel() == UpdateChannel.UNKNOWN &&
                        saved.updateChannelCode() != original.updateChannelCode()) {
                    status.setText(text("channelError"));
                    return;
                }
                populate(saved);
                status.setText(text("loadedBackup"));
            } catch (IOException | IllegalArgumentException failure) {
                errors.message("backupError");
            }
        });
        var actions = new FlowPane(12, 10, backup, restore, defaults, save);
        actions.setAlignment(Pos.CENTER_RIGHT);
        form = new VBox(12, heading("culture", culture), culture, validation, hint,
                heading("channel", channel), channel, new Separator(), unsaved, dangerous, scope, actions);
        form.setMaxWidth(700);
        form.getStyleClass().add("card");
        page = new VBox(16, form, status);
        page.setAlignment(Pos.TOP_CENTER);
        culture.textProperty().addListener(o -> validate());
        channel.valueProperty().addListener(o -> validate());
        unsaved.selectedProperty().addListener(o -> validate());
        dangerous.selectedProperty().addListener(o -> validate());
        reload();
    }

    private Label heading(String key, Control field) {
        var label = new Label(text(key));
        label.getStyleClass().add("heading");
        label.setLabelFor(field);
        return label;
    }

    private String text(String key) { return messages.getString(key); }

    void reload() {
        try {
            original = service.load().localPreferences();
            form.setDisable(false);
            populate(original);
        } catch (IOException | IllegalArgumentException invalid) {
            original = null;
            form.setDisable(true);
            save.setDisable(true);
            status.setText(text("invalid"));
        }
    }

    private Channel option(int code) {
        var value = UpdateChannel.fromCode(code);
        return new Channel(code, text(value.name()) + (value == UpdateChannel.UNKNOWN ? " (" + code + ")" : ""));
    }

    private void populate(LocalPreferences preferences) {
        culture.setText(preferences.culture());
        channel.getItems().setAll(option(0), option(1), option(2));
        if (original.updateChannel() == UpdateChannel.UNKNOWN) channel.getItems().add(option(original.updateChannelCode()));
        channel.setValue(option(preferences.updateChannelCode()));
        unsaved.setSelected(preferences.warnConfigNotSaved());
        dangerous.setSelected(preferences.warnDangerousConfig());
        validate();
    }

    private boolean validCulture() {
        try {
            return !new Locale.Builder().setLanguageTag(culture.getText()).build().getLanguage().isEmpty();
        } catch (IllformedLocaleException invalid) {
            return false;
        }
    }

    private LocalPreferences draft() {
        return new LocalPreferences(culture.getText(), unsaved.isSelected(), dangerous.isSelected(), channel.getValue().code());
    }

    private void validate() {
        if (original == null) return;
        String error = !validCulture() ? text("cultureError") : channel.getValue() == null ? text("channelError") : "";
        validation.setText(error);
        validation.setVisible(!error.isEmpty());
        save.setDisable(!error.isEmpty() || original.equals(draft()));
        status.setText(text(save.isDisabled() ? "shortcuts" : "changed"));
    }

    void stage(java.util.Map<String, String> fields) throws IOException {
        if (original == null || !original.equals(service.load().localPreferences())) throw new IOException("Stale settings");
        if (fields.containsKey("UpdateChannel")) {
            int code = Integer.parseInt(fields.get("UpdateChannel"));
            if (UpdateChannel.fromCode(code) == UpdateChannel.UNKNOWN && original.updateChannelCode() != code)
                throw new IOException("Unsupported channel");
            channel.setValue(option(code));
        }
        if (fields.containsKey("Culture")) culture.setText(fields.get("Culture"));
        if (fields.containsKey("WarnConfigNotSaved")) unsaved.setSelected(Boolean.parseBoolean(fields.get("WarnConfigNotSaved")));
        if (fields.containsKey("WarnDangerousConfig")) dangerous.setSelected(Boolean.parseBoolean(fields.get("WarnDangerousConfig")));
    }

    private void commit() {
        if (save.isDisabled()) return;
        errors.clear();
        try {
            if (!original.equals(service.load().localPreferences())) {
                status.setText(text("conflict"));
                return;
            }
            var value = draft();
            var patch = new JsonObject();
            if (!original.culture().equals(value.culture())) {
                patch.addProperty("Culture", value.culture());
            }
            if (original.warnConfigNotSaved() != value.warnConfigNotSaved()) {
                patch.addProperty("WarnConfigNotSaved", value.warnConfigNotSaved());
            }
            if (original.warnDangerousConfig() != value.warnDangerousConfig()) {
                patch.addProperty("WarnDangerousConfig", value.warnDangerousConfig());
            }
            if (original.updateChannelCode() != value.updateChannelCode()) {
                patch.addProperty("UpdateChannel", value.updateChannelCode());
            }
            if (!HistoryEditor.save(service, save, messages, password -> {
                if (!original.equals(service.load().localPreferences())) throw new IOException("Stale settings");
                original = service.updatePreferences(patch.toString(), password);
            })) return;
            populate(original);
            status.setText(text("saved"));
        } catch (IOException | IllegalArgumentException failure) {
            errors.message("failed");
        }
    }
}
