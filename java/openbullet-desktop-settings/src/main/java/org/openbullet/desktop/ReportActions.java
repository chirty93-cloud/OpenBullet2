package org.openbullet.desktop;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.stage.FileChooser;
import org.openbullet.reporting.ReportDocument;

import java.util.ResourceBundle;

/** Shared save dialog and background worker for an immutable report snapshot. */
final class ReportActions extends HBox {
    private final ResourceBundle texts;
    private final Button export = new Button();
    private final Label result = new Label();
    private final javafx.beans.property.BooleanProperty busy = new javafx.beans.property.SimpleBooleanProperty();
    private final javafx.beans.property.BooleanProperty empty = new javafx.beans.property.SimpleBooleanProperty(true);
    private ReportDocument report;
    private String filename;

    ReportActions(ResourceBundle texts, String key) {
        super(10);
        this.texts = texts;
        export.setId(key);
        export.setText(texts.getString(key));
        export.setOnAction(_ -> chooseTarget());
        export.disableProperty().bind(empty.or(busy));
        result.setWrapText(true);
        getChildren().addAll(export, result);
    }

    void update(ReportDocument document, String name) {
        report = document;
        filename = name;
        empty.set(document == null);
        if (!busy.get()) result.setText("");
    }

    private void chooseTarget() {
        var chooser = new FileChooser();
        chooser.setTitle(export.getText());
        chooser.setInitialFileName(filename);
        for (var format : ReportDocument.Format.values()) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(format.name(), "*" + format.suffix));
        }
        chooser.setSelectedExtensionFilter(chooser.getExtensionFilters().getFirst());
        var file = chooser.showSaveDialog(getScene().getWindow());
        if (file == null) return;
        var suffix = chooser.getSelectedExtensionFilter().getExtensions().getFirst().substring(1);
        var target = file.toPath();
        if (!file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(suffix)) {
            target = target.resolveSibling(file.getName() + suffix);
        }
        save(target);
    }

    java.util.concurrent.Future<Void> save(java.nio.file.Path target) {
        var snapshot = java.util.Objects.requireNonNull(report);
        var task = new javafx.concurrent.Task<Void>() {
            @Override protected Void call() throws Exception {
                snapshot.save(target);
                return null;
            }
        };
        busy.set(true);
        result.setText(texts.getString("reportSaving"));
        task.setOnSucceeded(_ -> finish("reportSaved"));
        task.setOnFailed(_ -> finish(task.getException() instanceof java.nio.file.FileAlreadyExistsException
                ? "reportExists" : "reportFailed"));
        Thread.startVirtualThread(task);
        return task;
    }

    private void finish(String key) {
        busy.set(false);
        result.setText(texts.getString(key));
    }
}
