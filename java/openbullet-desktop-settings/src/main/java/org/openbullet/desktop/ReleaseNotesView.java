package org.openbullet.desktop;

import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.openbullet.info.ReleaseNotes;

import java.util.ResourceBundle;

final class ReleaseNotesView {
    final VBox page;
    private final ResourceBundle texts;
    private final TextField search = new TextField();
    private final ComboBox<ReleaseNotes.Release> versions = new ComboBox<>();
    private final Label status = new Label();
    private final TextArea body = new TextArea();
    private ReleaseNotes notes;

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
        body.setId("releaseBody");
        body.setEditable(false);
        body.setWrapText(true);
        body.setPrefRowCount(20);
        VBox.setVgrow(body, Priority.ALWAYS);
        page = new VBox(12, scope, new HBox(10, versions, search, clear), status, body);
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
        filter();
    }

    private void filter() {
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

    private void display() {
        var entry = versions.getValue();
        body.setText(entry == null ? "" : entry.markdown());
        body.positionCaret(0);
    }
}
