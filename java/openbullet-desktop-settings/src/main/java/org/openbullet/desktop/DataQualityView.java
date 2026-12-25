package org.openbullet.desktop;

import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.openbullet.reporting.DataQuality;
import org.openbullet.reporting.ReportDocument;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.ResourceBundle;

final class DataQualityView extends TitledPane {
    private final ResourceBundle texts;
    private final Button open = new Button();
    private final ComboBox<String> separator = new ComboBox<>();
    private final CheckBox header = new CheckBox();
    private final Label status = new Label();
    private final TextArea preview = new TextArea();
    final ReportActions actions;

    DataQualityView(ResourceBundle texts) {
        this.texts = texts;
        actions = new ReportActions(texts, "qualityExport");
        setText(text("qualityTitle"));
        setId("qualityPanel");
        setExpanded(false);
        setAnimated(false);
        open.setId("qualityOpen");
        open.setText(text("qualityOpen"));
        open.setOnAction(_ -> {
            var chooser = new FileChooser();
            chooser.setTitle(getText());
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV, TXT, JSON",
                    "*.csv", "*.txt", "*.json", "*.CSV", "*.TXT", "*.JSON"));
            var file = chooser.showOpenDialog(getScene().getWindow());
            if (file != null) inspect(file.toPath());
        });
        separator.getItems().addAll(text("qualityComma"), text("qualitySemicolon"), text("qualityTab"));
        separator.getSelectionModel().selectFirst();
        separator.setAccessibleText(text("qualitySeparator"));
        header.setText(text("qualityHeader"));
        header.setSelected(true);
        var help = new Label(text("qualityHelp"));
        help.setWrapText(true);
        status.setWrapText(true);
        preview.setId("qualityPreview");
        preview.setEditable(false);
        preview.setWrapText(true);
        preview.setPrefRowCount(8);
        setContent(new VBox(8, help, new FlowPane(10, 8, new Label(text("qualitySeparator")),
                separator, header, open), status, preview, actions));
    }

    private String text(String key) { return texts.getString(key); }

    void inspect(Path file) {
        if (open.isDisabled()) return;
        var index = separator.getSelectionModel().getSelectedIndex();
        boolean skipHeader = header.isSelected();
        actions.update(null, null);
        preview.clear();
        busy(true, text("qualityBusy"));
        var task = new Task<DataQuality.Result>() {
            @Override protected DataQuality.Result call() throws Exception {
                return DataQuality.inspect(file, ",;\t".charAt(index), skipHeader);
            }
        };
        task.setOnFailed(_ -> busy(false, text("qualityFailed")));
        task.setOnSucceeded(_ -> {
            var result = task.getValue();
            String options = result.format().equals("CSV") ? " · " + separator.getItems().get(index)
                    + " · " + text(skipHeader ? "qualityHeader" : "qualityNoHeader") : "";
            display(result, options);
            busy(false, file.getFileName().toString());
        });
        Thread.startVirtualThread(task);
    }

    private void busy(boolean busy, String message) {
        open.setDisable(busy);
        separator.setDisable(busy);
        header.setDisable(busy);
        status.setText(message);
    }

    private void display(DataQuality.Result result, String options) {
        var sections = new ArrayList<ReportDocument.Section>();
        var title = getText() + " · " + result.format() + options;
        sections.add(new ReportDocument.Section(title, text("qualityCounts").formatted(
                result.records(), result.duplicates(), result.emptyFields(), result.errors())));
        if (!result.examples().isEmpty()) {
            var details = new StringBuilder();
            for (var item : result.examples()) {
                details.append("- ").append(item.record() == 0 ? text("qualityFile")
                        : text("qualityRow").formatted(item.record())).append(" · ")
                        .append(text("quality." + item.issue()));
                if (item.firstOccurrence() > 0) details.append(" · ")
                        .append(text("qualityFirst").formatted(item.firstOccurrence()));
                details.append('\n');
            }
            sections.add(new ReportDocument.Section(text("qualityExamples"), details.toString()));
        }
        var report = new ReportDocument(title, sections);
        preview.setText(report.markdown());
        preview.positionCaret(0);
        actions.update(report, "Data-quality");
    }
}
