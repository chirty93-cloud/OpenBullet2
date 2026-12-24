package org.openbullet.desktop;

import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import java.time.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import static org.openbullet.desktop.UpdateStorage.*;

final class UpdatePreferences extends VBox {
    private final UpdateStorage storage;
    private final TrustedKeys store;
    private final ResourceBundle texts;
    private final Runnable refresh;
    private final CheckBox enabled = new CheckBox();
    private final TextField count = field("backupCount"), days = field("backupDays"), limit = field("backupMiB");
    private final ListView<TrustedKeys.Key> keys = new ListView<>();
    private final Label keyStatus = new Label(), policyStatus = new Label();
    private final String current = System.getProperty("jpackage.app-version");
    private TrustedKeys.Snapshot snapshot;
    private final VBox retention, trust;

    UpdatePreferences(UpdateStorage storage, ResourceBundle texts, Runnable refresh) {
        super(12);
        this.storage = storage;
        this.store = new TrustedKeys(storage);
        this.texts = texts;
        this.refresh = refresh;
        enabled.setText(text("autoRetention"));
        enabled.setId("autoRetention");
        enabled.setWrapText(true);
        var save = button("saveRetention", this::save);
        save.getStyleClass().add("accent");
        var limits = new FlowPane(14, 8, group("backupCount", count), group("backupDays", days),
                group("backupMiB", limit));
        retention = new VBox(10, enabled, hint("retentionHint"), limits, save, policyStatus);
        retention.getStyleClass().add("card");
        keys.setId("trustedKeys");
        keys.setPrefHeight(132);
        keys.setPlaceholder(new Label(text("noKeys")));
        keys.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(TrustedKeys.Key key, boolean empty) {
                super.updateItem(key, empty);
                if (empty || key == null) { setText(null); return; }
                String validity = key.revoked() ? text("keyRevoked") : !key.valid(Instant.now()) ? text("keyInactive")
                        : key.expires() == null ? text("keyUnlimited")
                        : text("keyExpires") + " " + key.expires().atZone(ZoneId.systemDefault()).toLocalDate();
                setText(key.fingerprint() + "\n" + validity);
            }
        });
        var add = button("addTrust", () -> choose(null));
        var rotate = button("rotateTrust", () -> choose(selected()));
        var retire = button("retireTrust", this::retire);
        rotate.disableProperty().bind(keys.getSelectionModel().selectedItemProperty().isNull());
        retire.disableProperty().bind(rotate.disableProperty());
        var heading = new Label(text("trustedKeys"));
        heading.getStyleClass().add("heading");
        trust = new VBox(10, heading, hint("trustHint"), keys, new FlowPane(10, 8, add, rotate, retire), keyStatus);
        trust.getStyleClass().add("card");
        policyStatus.setWrapText(true);
        keyStatus.setWrapText(true);
        getChildren().addAll(retention, trust);
    }

    private TrustedKeys.Key selected() { return keys.getSelectionModel().getSelectedItem(); }
    private String text(String key) { return texts.getString(key); }

    private Label hint(String key) {
        var label = new Label(text(key));
        label.getStyleClass().add("hint");
        label.setWrapText(true);
        return label;
    }

    private Button button(String key, Runnable action) {
        var button = new Button(text(key));
        button.setId(key);
        button.setOnAction(e -> action.run());
        return button;
    }

    private static TextField field(String id) {
        var field = new TextField();
        field.setId(id);
        field.setPrefColumnCount(7);
        return field;
    }

    private VBox group(String key, TextField input) {
        var label = new Label(text(key));
        label.setLabelFor(input);
        return new VBox(4, label, input);
    }

    void reload() {
        run(retention, policyStatus, storage::policy, policy -> {
            enabled.setSelected(policy.enabled());
            count.setText(Integer.toString(policy.count()));
            days.setText(Integer.toString(policy.days()));
            limit.setText(Integer.toString(policy.mib()));
        });
        loadKeys("");
    }

    private void loadKeys(String message) {
        run(trust, keyStatus, store::load, state -> {
            snapshot = state;
            keys.getItems().setAll(state.keys());
            keyStatus.setText(message);
        });
    }

    private void save() {
        Policy policy;
        try {
            policy = new Policy(enabled.isSelected(), Integer.parseInt(count.getText().strip()),
                    Integer.parseInt(days.getText().strip()), Integer.parseInt(limit.getText().strip()));
        } catch (IllegalArgumentException invalid) {
            policyStatus.setText(text("invalidLimits"));
            return;
        }
        run(retention, policyStatus, () -> storage.preview(policy, current, Instant.now()), preview -> {
            if (policy.enabled() && !confirm(text("retentionConfirm").formatted(preview.expired().size(),
                    preview.bytes() / (double) MIB))) return;
            run(retention, policyStatus, () -> {
                storage.saveAndPrune(policy, preview, current);
                return preview.expired().size();
            }, removed -> {
                policyStatus.setText(text("retentionSaved").formatted(removed));
                refresh.run();
            });
        });
    }

    private boolean confirm(String message) {
        var dialog = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.CANCEL, ButtonType.OK);
        dialog.setHeaderText(text("updates"));
        dialog.initOwner(getScene().getWindow());
        return dialog.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void choose(TrustedKeys.Key old) {
        var chooser = new FileChooser();
        chooser.setTitle(text("addTrust"));
        var file = chooser.showOpenDialog(getScene().getWindow());
        if (file == null) return;
        run(trust, keyStatus, () -> TrustedKeys.inspect(file.toPath()), key -> {
            var dialog = new TextInputDialog();
            dialog.initOwner(getScene().getWindow());
            dialog.setTitle(text("trustedKeys"));
            dialog.setHeaderText((old == null ? "" : text("replaceKey").formatted(old.fingerprint()) + "\n")
                    + text("newKey").formatted(key.fingerprint()));
            dialog.setContentText(text("confirmFingerprint"));
            dialog.getDialogPane().setPrefWidth(640);
            dialog.getEditor().setPrefColumnCount(42);
            dialog.showAndWait().ifPresent(value -> change(old, key, value));
        });
    }

    private void retire() {
        var key = selected();
        if (key != null && confirm(text("retireWarning").formatted(key.fingerprint())))
            change(key, null, "");
    }

    private void change(TrustedKeys.Key old, TrustedKeys.Key key, String confirmation) {
        var expected = snapshot;
        run(trust, keyStatus, () -> {
            store.change(expected, old, key, confirmation);
            return text("trustSaved");
        }, this::loadKeys);
    }

    private <T> void run(VBox section, Label status, Callable<T> work, Consumer<T> done) {
        if (section.isDisable()) return;
        section.setDisable(true);
        status.setText(text("checking"));
        var task = new Task<T>() {
            @Override protected T call() throws Exception { return work.call(); }
        };
        task.setOnSucceeded(event -> {
            section.setDisable(false);
            status.setText("");
            if (getScene() != null) done.accept(task.getValue());
        });
        task.setOnFailed(event -> {
            section.setDisable(false);
            status.setText(text(section == trust ? "trustError" : "retentionError"));
        });
        Thread.startVirtualThread(task);
    }
}
