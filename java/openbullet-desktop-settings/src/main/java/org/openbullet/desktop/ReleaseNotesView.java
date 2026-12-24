package org.openbullet.desktop;

import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.openbullet.info.ReleaseNotes;
import org.openbullet.info.ReleaseExport;
import javafx.stage.FileChooser;

import java.util.ResourceBundle;

final class ReleaseNotesView {
    final VBox page;
    private final ResourceBundle texts;
    private final TextField search = new TextField();
    private final ComboBox<ReleaseNotes.Release> versions = new ComboBox<>();
    private final CheckBox compare = new CheckBox();
    private final ComboBox<String> from = new ComboBox<>();
    private final ComboBox<String> to = new ComboBox<>();
    private final Label status = new Label();
    private final TextArea body = new TextArea();
    private ReleaseNotes notes;
    private ReleaseExport report;
    private final Button export = new Button();
    private final Label result = new Label();
    private final javafx.beans.property.BooleanProperty busy = new javafx.beans.property.SimpleBooleanProperty();

    ReleaseNotesView(ResourceBundle texts) {
        this.texts = texts;
        var scope = new Label(texts.getString("releaseScope"));
        scope.setWrapText(true);
        search.setId("releaseSearch");
        search.setPromptText(texts.getString("releaseSearch"));
        search.setAccessibleText(search.getPromptText());
        search.textProperty().addListener((_, _, _) -> filter());
        HBox.setHgrow(search, Priority.ALWAYS);
        versions.setId("releaseVersions");
        versions.setAccessibleText(texts.getString("releases"));
        versions.setConverter(new javafx.util.StringConverter<>() {
            public String toString(ReleaseNotes.Release entry) { return entry == null ? "" : entry.title(); }
            public ReleaseNotes.Release fromString(String value) { throw new UnsupportedOperationException(); }
        });
        versions.valueProperty().addListener((_, _, _) -> display());
        var clear = new Button(texts.getString("releaseClear"));
        clear.setOnAction(_ -> search.clear());
        status.setId("releaseStatus");
        body.setId("releaseBody");
        body.setEditable(false);
        body.setWrapText(true);
        body.setPrefRowCount(20);
        VBox.setVgrow(body, Priority.ALWAYS);
        compare.setId("releaseCompare");
        compare.setText(texts.getString("releaseCompare"));
        compare.selectedProperty().addListener((_, _, _) -> filter());
        var range = new javafx.scene.layout.FlowPane(10, 8,
                endpoint(from, "releaseFrom"), from, endpoint(to, "releaseTo"), to);
        range.visibleProperty().bind(compare.selectedProperty());
        range.managedProperty().bind(range.visibleProperty());
        versions.visibleProperty().bind(compare.selectedProperty().not());
        versions.managedProperty().bind(versions.visibleProperty());
        export.setId("releaseExport");
        export.setText(texts.getString("releaseExport"));
        export.setOnAction(_ -> chooseTarget());
        export.disableProperty().bind(body.textProperty().isEmpty().or(busy));
        var actions = new HBox(10, export, result);
        actions.visibleProperty().bind(compare.selectedProperty());
        actions.managedProperty().bind(actions.visibleProperty());
        page = new VBox(12, scope, compare, range, new HBox(10, versions, search, clear), status, actions, body);
    }

    private void chooseTarget() {
        var chooser = new FileChooser();
        chooser.setTitle(texts.getString("releaseExport"));
        chooser.setInitialFileName("OpenBullet-" + report.from() + "-" + report.to());
        for (var format : ReleaseExport.Format.values()) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(format.name(), "*" + format.suffix));
        }
        chooser.setSelectedExtensionFilter(chooser.getExtensionFilters().getFirst());
        var file = chooser.showSaveDialog(page.getScene().getWindow());
        if (file == null) return;
        var suffix = chooser.getSelectedExtensionFilter().getExtensions().getFirst().substring(1);
        var target = file.toPath();
        if (!file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(suffix)) {
            target = target.resolveSibling(file.getName() + suffix);
        }
        save(target);
    }

    java.util.concurrent.Future<Void> save(java.nio.file.Path target) {
        var snapshot = report;
        var task = new javafx.concurrent.Task<Void>() {
            @Override protected Void call() throws Exception {
                snapshot.save(target);
                return null;
            }
        };
        busy.set(true);
        result.setText(texts.getString("releaseSaving"));
        task.setOnSucceeded(_ -> finish("releaseSaved"));
        task.setOnFailed(_ -> finish(task.getException() instanceof java.nio.file.FileAlreadyExistsException
                ? "releaseExists" : "releaseFailed"));
        Thread.startVirtualThread(task);
        return task;
    }

    private void finish(String key) {
        busy.set(false);
        result.setText(texts.getString(key));
    }

    private Label endpoint(ComboBox<String> box, String key) {
        box.setId(key);
        box.valueProperty().addListener((_, _, _) -> filter());
        var label = new Label(texts.getString(key));
        label.setLabelFor(box);
        return label;
    }

    private void populate(ComboBox<String> box, int fallback) {
        String previous = box.getValue();
        var values = notes.releases().stream().map(ReleaseNotes.Release::version).toList();
        box.getItems().setAll(values);
        box.setValue(previous != null && values.contains(previous) ? previous : values.get(fallback));
    }

    void enter() {
        if (notes == null) refresh();
    }

    void refresh() {
        try {
            notes = ReleaseNotes.bundled();
        } catch (IllegalStateException | java.io.UncheckedIOException | java.time.DateTimeException failure) {
            notes = null;
        }
        search.setDisable(notes == null);
        compare.setDisable(notes == null || notes.releases().size() < 2);
        if (compare.isDisabled()) compare.setSelected(false);
        if (notes != null) {
            populate(from, Math.min(1, notes.releases().size() - 1));
            populate(to, 0);
        }
        filter();
    }

    private void filter() {
        report = null;
        if (!busy.get()) result.setText("");
        if (compare.isSelected() && notes != null) {
            displayRange();
            return;
        }
        var previous = versions.getValue();
        var matches = notes == null ? java.util.List.<ReleaseNotes.Release>of() : notes.search(search.getText());
        versions.getItems().setAll(matches);
        versions.setDisable(matches.isEmpty());
        if (matches.isEmpty()) versions.setValue(null);
        else if (previous != null && matches.contains(previous)) versions.getSelectionModel().select(previous);
        else versions.getSelectionModel().selectFirst();
        status.setText(notes == null ? texts.getString("releaseUnavailable")
                : matches.isEmpty() ? texts.getString("releaseEmpty")
                : texts.getString("releaseCount").formatted(matches.size(), notes.releases().size()));
        display();
    }

    private void displayRange() {
        body.clear();
        if (from.getValue() == null || to.getValue() == null) return;
        try {
            var entries = notes.between(from.getValue(), to.getValue());
            var matches = ReleaseNotes.search(entries, search.getText());
            status.setText(entries.isEmpty() ? texts.getString("releaseSame")
                    : matches.isEmpty() ? texts.getString("releaseEmpty")
                    : texts.getString("releaseCount").formatted(matches.size(), entries.size()));
            if (!matches.isEmpty()) report = new ReleaseExport(from.getValue(), to.getValue(), matches);
            body.setText(ReleaseNotes.markdown(matches));
            body.positionCaret(0);
        } catch (IllegalArgumentException reversed) {
            status.setText(texts.getString("releaseOrder"));
        }
    }

    private void display() {
        var entry = versions.getValue();
        body.setText(entry == null ? "" : entry.markdown());
        body.positionCaret(0);
    }
}
