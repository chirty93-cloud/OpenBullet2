package org.openbullet.desktop;

import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;

import java.time.ZoneId;
import java.time.format.*;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import static org.openbullet.desktop.UpdateArchive.*;

final class UpdateHistoryView {
    final VBox page;
    private final UpdateArchive archive;
    private final ResourceBundle texts;
    private final ListView<Entry> entries = new ListView<>();
    private final Label status = new Label();
    private final Button verify;
    private final Button restore;
    private final Button remove;
    private final ProgressIndicator working = new ProgressIndicator();
    private boolean busy;
    private final UpdatePreferences preferences;
    private final Label disk = new Label();
    private java.util.Map<String, Long> sizes = java.util.Map.of();

    UpdateHistoryView(UpdateArchive archive, ResourceBundle texts) {
        this.archive = archive;
        this.texts = texts;
        var date = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT, FormatStyle.MEDIUM)
                .withLocale(texts.getLocale()).withZone(ZoneId.systemDefault());
        entries.setId("updateEvents");
        entries.setPrefHeight(285);
        entries.setPlaceholder(new Label(text("noUpdates")));
        entries.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(Entry entry, boolean empty) {
                super.updateItem(entry, empty);
                if (empty || entry == null) { setText(null); return; }
                var plan = entry.plan();
                var versions = entry.event() == Event.RESTORED ? plan.next() + " → " + plan.previous()
                        : plan.previous() + " → " + plan.next();
                setText(date.format(entry.time()) + "    " + versions + "    " + text("event" + entry.event())
                        + (entry.available() ? "   ·   " + text("backupAvailable") + "  " + size(entry.id()) : ""));
            }
        });
        verify = button("checkBackup", Action.VERIFY);
        restore = button("rollbackBackup", Action.REVERT);
        remove = button("removeBackup", Action.REMOVE);
        working.setMaxSize(22, 22);
        working.managedProperty().bind(working.visibleProperty());
        var help = new Label(text("updatesHelp"));
        help.setWrapText(true);
        status.setWrapText(true);
        var actions = new FlowPane(10, 10, verify, restore, remove, working);
        preferences = new UpdatePreferences(archive.storage(), texts, this::refreshEvents);
        disk.setWrapText(true);
        disk.setId("updateStorage");
        disk.getStyleClass().add("heading");
        page = new VBox(16, disk, help, entries, actions, status, preferences);
        entries.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> controls());
        controls();
    }

    private String text(String key) { return texts.getString(key); }

    private void controls() {
        var entry = entries.getSelectionModel().getSelectedItem();
        boolean unavailable = busy || entry == null || !entry.available();
        working.setVisible(busy);
        verify.setDisable(unavailable);
        remove.setDisable(unavailable);
        restore.setDisable(unavailable || !entry.plan().next().equals(System.getProperty("jpackage.app-version")));
    }

    private Button button(String key, Action action) {
        var button = new Button(text(key));
        button.setId(key);
        button.setOnAction(event -> manage(action));
        return button;
    }

    void refresh() {
        preferences.reload();
        refreshEvents();
    }

    private String size(String id) {
        return "%.1f MiB".formatted(sizes.getOrDefault(id, 0L) / (double) UpdateStorage.MIB);
    }

    private void refreshEvents() {
        record Data(java.util.List<Entry> rows, UpdateStorage.Usage usage) {}
        run(() -> new Data(archive.list(), archive.storage().usage()), data -> {
            sizes = data.usage().sizes();
            disk.setText(text("updateStorage").formatted(data.usage().total() / (double) UpdateStorage.MIB,
                    data.usage().free() / (double) UpdateStorage.MIB));
            entries.getItems().setAll(data.rows());
            entries.refresh();
            status.setText("");
        });
    }

    private void manage(Action action) {
        var entry = entries.getSelectionModel().getSelectedItem();
        if (entry == null || busy) return;
        var owner = (Stage) page.getScene().getWindow();
        if (action != Action.VERIFY) {
            var prompt = new Alert(Alert.AlertType.CONFIRMATION,
                    text(action == Action.REMOVE ? "removeBackupConfirm" : "rollbackConfirm")
                            .formatted(entry.plan().previous(), entry.plan().next()), ButtonType.CANCEL, ButtonType.OK);
            prompt.setHeaderText(text("updates"));
            prompt.initOwner(owner);
            if (prompt.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        }
        run(() -> archive.manage(entry, action), session -> {
            switch (action) {
                case VERIFY -> status.setText(text("packagesVerified"));
                case REMOVE -> refreshEvents();
                case REVERT -> new UpdateDialog(owner, texts).handoff(session, DesktopInstaller.Mode.REVERT);
            }
        });
    }

    private <T> void run(Callable<T> work, Consumer<T> done) {
        if (busy) return;
        busy = true;
        status.setText("");
        controls();
        var task = new Task<T>() {
            @Override protected T call() throws Exception { return work.call(); }
        };
        task.setOnSucceeded(event -> {
            busy = false;
            controls();
            done.accept(task.getValue());
        });
        task.setOnFailed(event -> {
            busy = false;
            controls();
            status.setText(text("archiveFailed"));
        });
        Thread.startVirtualThread(task);
    }
}
