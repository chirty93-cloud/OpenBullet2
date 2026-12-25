package org.openbullet.desktop;

import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.DirectoryChooser;
import javafx.util.StringConverter;
import org.openbullet.reporting.CheckReport;
import org.openbullet.reporting.ReportDocument;
import org.openbullet.scenarios.ScenarioLibrary;
import org.openbullet.reporting.ReportHistory;
import org.openbullet.reporting.ReportHistory.Measurement;

import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

/** Read-only browser of one verified CLI archive at a time. */
final class ReportsView {
    private static final DateTimeFormatter DATE = DateTimeFormatter
            .ofPattern("uuuu-MM-dd HH:mm:ss 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);
    private final ResourceBundle texts;
    private final Button choose = new Button();
    private final Label status = new Label();
    private final TextField query = new TextField();
    private final ComboBox<String> filter = new ComboBox<>();
    private final ListView<Measurement> history = new ListView<>();
    private final CheckBox compare = new CheckBox();
    private final ComboBox<Measurement> earlier = new ComboBox<>();
    private final TextArea preview = new TextArea();
    private Path directory;
    private List<Measurement> rows = List.of();
    private Task<List<Measurement>> running;
    final ReportActions actions;
    final HistoryTrends trends;
    private final DatePicker from = new DatePicker(), to = new DatePicker();
    final VBox page;

    final SimulationReports simulations;

    ReportsView(ResourceBundle texts, ScenarioLibrary archive, ScenarioLibrary library) {
        simulations = new SimulationReports(texts, archive);
        this.texts = texts;
        trends = new HistoryTrends(texts, row -> {
            history.getSelectionModel().select(row);
            history.scrollTo(row);
        });
        actions = new ReportActions(texts, "reportsExport");
        choose.setId("reportsOpen");
        choose.setText(text("reportsOpen"));
        choose.setOnAction(_ -> {
            var dialog = new DirectoryChooser();
            dialog.setTitle(choose.getText());
            var selected = dialog.showDialog(pageWindow());
            if (selected != null) open(selected.toPath());
        });
        status.setId("reportsStatus");
        status.setWrapText(true);
        status.setText(text("reportsHint"));
        query.setId("reportsQuery");
        query.setPromptText(text("reportsQuery"));
        query.setAccessibleText(query.getPromptText());
        query.textProperty().addListener((_, _, _) -> filterRows());
        filter.setId("reportsFilter");
        filter.setAccessibleText(text("reportsFilter"));
        for (String key : List.of("all", "passed", "failed", "regression", "improvement", "unchanged", "unknown", "baseline"))
            filter.getItems().add(text("reports." + key));
        filter.getSelectionModel().selectFirst();
        filter.setOnAction(_ -> filterRows());
        var clear = new Button(text("releaseClear"));
        clear.setOnAction(_ -> resetFilters());
        var resetDates = new Button(text("reportsResetDates"));
        resetDates.disableProperty().bind(from.valueProperty().isNull().and(to.valueProperty().isNull()));
        resetDates.setOnAction(_ -> { from.setValue(null); to.setValue(null); });
        var dates = new FlowPane(10, 6, dateLabel(from, "reportsFrom"), from, dateLabel(to, "reportsTo"), to, resetDates);
        history.setId("reportsHistory");
        history.setAccessibleText(text("reports"));
        history.setPrefHeight(145);
        history.setPlaceholder(new Label(text("reportsEmpty")));
        history.setCellFactory(_ -> new ListCell<>() {
            @Override protected void updateItem(Measurement row, boolean empty) {
                super.updateItem(row, empty);
                setText(empty || row == null ? null : description(row) + "   ·   " + text("reports." + row.trend()));
            }
        });
        history.getSelectionModel().selectedItemProperty().addListener((_, _, _) -> select());
        compare.setId("reportsCompare");
        compare.setText(text("reportsCompare"));
        compare.selectedProperty().addListener((_, _, _) -> display());
        earlier.setId("reportsEarlier");
        earlier.setAccessibleText(compare.getText());
        earlier.disableProperty().bind(compare.selectedProperty().not().or(compare.disableProperty()));
        earlier.setConverter(new StringConverter<>() {
            @Override public String toString(Measurement item) { return item == null ? "" : description(item); }
            @Override public Measurement fromString(String value) { throw new UnsupportedOperationException(); }
        });
        earlier.valueProperty().addListener((_, _, _) -> display());
        preview.setId("reportsPreview");
        preview.setEditable(false);
        preview.setWrapText(true);
        preview.setPrefRowCount(12);
        VBox.setVgrow(preview, Priority.ALWAYS);
        HBox.setHgrow(query, Priority.ALWAYS);
        page = new VBox(10, simulations, new ParallelView(texts, library, archive),
                new ScenarioAuditView(texts, library), new DataQualityView(texts),
                new FlowPane(12, 8, choose, status), new HBox(10, filter, query, clear),
                dates, trends, history, new FlowPane(10, 8, compare, earlier), preview, actions);
        select();
    }

    private Label dateLabel(DatePicker date, String key) {
        date.setId(key);
        date.setEditable(false);
        date.setPrefWidth(155);
        date.valueProperty().addListener((_, _, _) -> filterRows());
        var label = new Label(text(key));
        label.setLabelFor(date);
        return label;
    }

    private javafx.stage.Window pageWindow() { return page.getScene().getWindow(); }

    private String text(String key) { return texts.getString(key); }

    private String description(Measurement row) {
        return "#" + row.number() + "   " + DATE.format(row.recordedAt()) + "   " + row.host()
                + "   " + text(row.valid() ? "reports.passed" : "reports.failed");
    }

    void open(Path path) {
        directory = path;
        resetFilters();
        compare.setSelected(false);
        refresh();
    }

    private void resetFilters() {
        query.clear();
        filter.getSelectionModel().selectFirst();
        from.setValue(null);
        to.setValue(null);
    }

    void leave() {
        if (running != null) running.cancel();
        running = null;
        choose.setDisable(false);
        rows = List.of();
        trends.update(rows);
        history.getItems().clear();
        select();
    }

    void refresh() {
        if (directory == null || running != null) return;
        var path = directory;
        leave();
        choose.setDisable(true);
        status.setText(text("checking"));
        var task = new Task<List<Measurement>>() {
            @Override protected List<Measurement> call() throws Exception {
                return ReportHistory.browse(path).reversed();
            }
        };
        running = task;
        task.setOnSucceeded(_ -> {
            if (running != task) return;
            running = null;
            rows = task.getValue();
            if (rows.isEmpty()) status.setText(text("reportsNoArchive"));
            else filterRows();
            choose.setDisable(false);
        });
        task.setOnFailed(_ -> {
            if (running != task) return;
            running = null;
            status.setText(text("reportsInvalid"));
            choose.setDisable(false);
        });
        Thread.startVirtualThread(task);
    }

    private void filterRows() {
        if (rows.isEmpty()) return;
        var start = from.getValue();
        var end = to.getValue();
        if (start != null && end != null && start.isAfter(end)) {
            status.setText(text("reportsDateOrder"));
            history.getItems().clear();
            trends.update(List.of());
            select();
            return;
        }
        String needle = query.getText().strip().toLowerCase(Locale.ROOT);
        int option = filter.getSelectionModel().getSelectedIndex();
        var matches = rows.stream().filter(row -> {
            var day = row.recordedAt().atZone(ZoneOffset.UTC).toLocalDate();
            return (start == null || !day.isBefore(start)) && (end == null || !day.isAfter(end));
        }).filter(row -> switch (option) {
            case 0 -> true;
            case 1 -> row.valid();
            case 2 -> !row.valid();
            default -> text("reports." + row.trend()).equals(filter.getValue());
        }).filter(row -> description(row).toLowerCase(Locale.ROOT).contains(needle)).toList();
        status.setText(text("reportsCount").formatted(matches.size(), rows.size()));
        trends.update(matches);
        history.getItems().setAll(matches);
        history.getSelectionModel().selectFirst();
        select();
    }

    private void select() {
        var row = history.getSelectionModel().getSelectedItem();
        trends.select(row);
        earlier.setValue(null);
        earlier.getItems().setAll(rows.stream().filter(r -> row != null && r.number() < row.number()).toList());
        compare.setDisable(earlier.getItems().isEmpty());
        if (compare.isDisabled()) compare.setSelected(false);
        else earlier.getSelectionModel().selectFirst();
        display();
    }

    private void display() {
        var row = history.getSelectionModel().getSelectedItem();
        var before = earlier.getValue();
        if (row == null || compare.isSelected() && (before == null || before.number() >= row.number())) {
            preview.clear();
            actions.update(null, null);
            return;
        }
        var sections = new ArrayList<ReportDocument.Section>();
        String name = "OpenBullet-report-" + row.number();
        if (compare.isSelected()) {
            var change = row.since(before);
            String summary = text("reports." + change.trend());
            if (change.invalidIdsDelta() != null) {
                summary += "\n" + text("invalidIds") + ": %+d\n".formatted(change.invalidIdsDelta())
                        + text("foreignKeys") + ": %+d".formatted(change.foreignKeyViolationsDelta());
            }
            sections.add(new ReportDocument.Section("#" + before.number() + " → #" + row.number(), summary));
            sections.addAll(details(before));
            name = "OpenBullet-compare-" + before.number() + "-" + row.number();
        }
        sections.addAll(details(row));
        var document = new ReportDocument(text("reports") + " | " + row.host(), sections);
        preview.setText(document.markdown());
        preview.positionCaret(0);
        actions.update(document, name);
    }

    private List<ReportDocument.Section> details(Measurement row) {
        return new CheckReport(text("reports"), text("tablesChecked"), text("invalidIds"), text("foreignKeys"))
                .add(description(row), text("reportsConfig") + ": " + text("reports." + row.config()), null)
                .add(text("diagnostics"), text("reports." + row.diagnose()), row.diagnostics())
                .add(text("databaseTitle"), text("reports." + row.integrity()), row.counts())
                .document().sections();
    }
}
