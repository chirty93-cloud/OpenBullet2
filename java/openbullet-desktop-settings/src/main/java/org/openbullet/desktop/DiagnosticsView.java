package org.openbullet.desktop;

import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import org.openbullet.database.CoreIntegrityRepository;
import org.openbullet.database.DatabaseBackup;
import org.openbullet.database.SqliteDatabase;
import org.openbullet.reporting.CheckReport;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ResourceBundle;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Local, read-only checks. Only counts and message keys leave the worker thread. */
final class DiagnosticsView {
    record Result(String settings, String database, CoreIntegrityRepository.Report report, Throwable failure) {}

    private final Appearance model;
    private final ResourceBundle messages;
    private final DesktopErrors errors;
    private final Label settings = new Label();
    private final Label database = new Label();
    private final Label referenceName = new Label();
    private final Label[] counts = {new Label(), new Label(), new Label()};
    private final Button run = new Button();
    private final Button choose = new Button();
    private final Button forget = new Button();
    private Path reference;
    private Task<Result> running;
    final VBox page;
    final E2eMonitor monitor;
    final ReportActions diagnosticsExport;
    final ReportActions integrityExport;

    DiagnosticsView(Appearance model, ResourceBundle messages, DesktopErrors errors) {
        this.model = model;
        this.messages = messages;
        this.errors = errors;
        settings.setId("settingsCheck");
        settings.setWrapText(true);
        database.setId("databaseCheck");
        database.setWrapText(true);
        run.setId("runChecks");
        run.setText(text("runChecks"));
        run.getStyleClass().add("accent");
        run.setOnAction(e -> refresh());
        choose.setId("chooseReference");
        choose.setText(text("chooseReference"));
        choose.setOnAction(e -> {
            var dialog = new FileChooser();
            dialog.setTitle(text("chooseReference"));
            dialog.getExtensionFilters().add(new FileChooser.ExtensionFilter("SQLite", "*.db", "*.sqlite", "*.sqlite3"));
            var file = dialog.showOpenDialog(choose.getScene().getWindow());
            if (file != null) selectReference(file.toPath());
        });
        forget.setId("forgetReference");
        forget.setText(text("forgetReference"));
        forget.setOnAction(e -> selectReference(null));
        referenceName.setText(text("noReference"));
        referenceName.setWrapText(true);
        var metrics = new FlowPane(16, 10);
        int i = 0;
        for (String key : new String[]{"tablesChecked", "invalidIds", "foreignKeys"}) {
            var value = counts[i++];
            value.setId(key);
            value.getStyleClass().add("title");
            var metric = new VBox(4, value, label(key, "hint"));
            metric.getStyleClass().add("metric");
            metrics.getChildren().add(metric);
        }
        var config = new VBox(10, label("settingsCheckTitle", "heading"), settings);
        var data = new VBox(14, label("databaseTitle", "heading"), label("databaseHint", "hint"),
                new FlowPane(10, 10, choose, forget), referenceName, new Separator(), database, metrics);
        config.getStyleClass().add("card");
        data.getStyleClass().add("card");
        diagnosticsExport = new ReportActions(messages, "diagnosticsExport");
        integrityExport = new ReportActions(messages, "integrityExport");
        monitor = new E2eMonitor(messages, model.e2eRuns());
        page = new VBox(16, monitor, config, data, run, diagnosticsExport, integrityExport);
    }

    private String text(String key) { return messages.getString(key); }

    private Label label(String key, String style) {
        var label = new Label(text(key));
        label.getStyleClass().add(style);
        label.setWrapText(true);
        return label;
    }

    void selectReference(Path file) {
        reference = file;
        referenceName.setText(file == null ? text("noReference") : text("referenceSelected") + "  " + file.getFileName());
        refresh();
    }

    static Result inspect(Appearance model, Path reference) {
        String config;
        try {
            var ui = model.load();
            config = !model.hasDocument() ? "defaultsOnly" :
                    model.palette(ui, null).invalid().isEmpty() ? "settingsOK" : "badColors";
        } catch (IOException | IllegalArgumentException invalid) {
            config = "invalid";
        }
        Path db = model.database();
        try {
            if (Files.notExists(db, NOFOLLOW_LINKS)) return new Result(config, "noDatabase", null, null);
            if (!Files.isRegularFile(db, NOFOLLOW_LINKS)) return new Result(config, "invalidDatabase", null, null);
            if (reference == null) return new Result(config, "needsReference", null, null);
            if (!Files.isRegularFile(reference, NOFOLLOW_LINKS) || Files.isSameFile(db, reference))
                return new Result(config, "invalidReference", null, null);
            var expected = DatabaseBackup.inspectSchema(reference);
            var report = new CoreIntegrityRepository(new SqliteDatabase(db)).inspectFull(expected);
            return new Result(config, report.valid() ? "checksPassed" : "violations", report, null);
        } catch (IOException | SQLException | IllegalArgumentException failure) {
            return new Result(config, "checkFailed", null, failure);
        }
    }

    void leave() {
        monitor.stop();
        if (running != null) running.cancel();
        running = null;
    }

    void refresh() {
        if (running != null) return;
        diagnosticsExport.update(null, null);
        integrityExport.update(null, null);
        errors.clear();
        settings.setText(text("checking"));
        database.setText(text("checking"));
        for (var value : counts) value.setText("—");
        Path selected = reference;
        var task = new Task<Result>() {
            @Override protected Result call() { return inspect(model, selected); }
        };
        running = task;
        setBusy(true);
        task.setOnSucceeded(e -> finish(task, task.getValue()));
        task.setOnFailed(e -> finish(task, new Result("checkFailed", "checkFailed", null, task.getException())));
        Thread.startVirtualThread(task);
    }

    private void setBusy(boolean busy) {
        choose.setDisable(busy);
        forget.setDisable(busy || reference == null);
        run.setDisable(busy);
    }

    private CheckReport report(String title) {
        return new CheckReport(text(title), text("tablesChecked"), text("invalidIds"), text("foreignKeys"));
    }

    private void finish(Task<Result> task, Result result) {
        if (running != task) return;
        running = null;
        setBusy(false);
        settings.setText(text(result.settings()));
        database.setText(text(result.database()));
        var metrics = result.report();
        var values = metrics == null ? null : new CheckReport.Counts(
                metrics.tablesChecked(), metrics.invalidIds(), metrics.foreignKeyViolations());
        var summary = report("diagnostics").add(text("settingsCheckTitle"), settings.getText(), null)
                .add(text("databaseTitle"), database.getText(), values);
        diagnosticsExport.update(summary.document(), "OpenBullet-diagnostics");
        if (values != null) {
            var integrity = report("databaseTitle").add(text("databaseTitle"), database.getText(), values);
            integrityExport.update(integrity.document(), "OpenBullet-integrity");
        }
        if (result.failure() != null) errors.report(result.failure());
        if (result.report() != null) {
            var report = result.report();
            counts[0].setText(Integer.toString(report.tablesChecked()));
            counts[1].setText(Long.toString(report.invalidIds()));
            counts[2].setText(Long.toString(report.foreignKeyViolations()));
        }
    }
}
