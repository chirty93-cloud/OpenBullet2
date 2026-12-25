package org.openbullet.desktop;

import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import org.openbullet.reporting.ReportDocument;
import org.openbullet.scenarios.ScenarioAudit;
import org.openbullet.scenarios.ScenarioLibrary;

import java.util.List;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

final class ScenarioAuditView extends TitledPane {
    private final ResourceBundle texts;
    private final ScenarioLibrary library;
    private final Button start = new Button(), cancel = new Button();
    private final Label status = new Label();
    private final ListView<String> rows = new ListView<>();
    private final ReportActions actions;

    ScenarioAuditView(ResourceBundle texts, ScenarioLibrary library) {
        this.texts = texts;
        this.library = library;
        actions = new ReportActions(texts, "auditExport");
        setText(text("auditTitle"));
        setId("auditPanel");
        setAnimated(false);
        setExpanded(false);
        start.setText(text("auditStart"));
        start.setId("auditStart");
        start.setOnAction(_ -> inspect());
        cancel.setText(text("auditCancel"));
        cancel.setDisable(true);
        status.setId("auditStatus");
        status.setWrapText(true);
        rows.setId("auditRows");
        rows.setPrefHeight(170);
        rows.setPlaceholder(new Label(text("auditEmpty")));
        var help = new Label(text("auditHelp"));
        help.setWrapText(true);
        setContent(new VBox(8, help, new FlowPane(8, 8, start, cancel), status, rows, actions));
    }

    private String text(String key) { return texts.getString(key); }

    private void inspect() {
        rows.getItems().clear();
        actions.update(null, null);
        start.setDisable(true);
        cancel.setDisable(false);
        var task = new Task<ScenarioAudit>() {
            @Override protected ScenarioAudit call() throws Exception {
                updateMessage(text("scenarioBusy"));
                return ScenarioAudit.inspect(library, this::isCancelled, n -> {
                    if (n == 1 || n % 25 == 0) updateMessage(text("auditProgress").formatted(n));
                });
            }
        };
        status.textProperty().bind(task.messageProperty());
        cancel.setOnAction(_ -> task.cancel());
        task.setOnCancelled(_ -> finish(text("auditCancelled")));
        task.setOnFailed(_ -> finish(text("scenarioFailed")));
        task.setOnSucceeded(_ -> display(task.getValue()));
        Thread.startVirtualThread(task);
    }

    private void finish(String message) {
        status.textProperty().unbind();
        status.setText(message);
        cancel.setDisable(true);
        cancel.setOnAction(null);
        start.setDisable(false);
    }

    private void display(ScenarioAudit audit) {
        var summary = new StringBuilder(text("auditTotal").formatted(audit.entries().size(), audit.readings()));
        for (var state : ScenarioAudit.Status.values())
            summary.append(" · ").append(text("audit." + state)).append(" ").append(audit.count(state));
        finish(summary.toString());
        if (audit.entries().isEmpty()) return;
        var lines = audit.entries().stream().map(entry -> entry.name() + " · " + text("audit." + entry.status())
                + (entry.version() == 0 ? "" : text("auditInfo").formatted(entry.version(), entry.readings()))).toList();
        rows.getItems().setAll(lines);
        var section = new ReportDocument.Section(getText(), summary + "\n\n"
                + lines.stream().map(line -> "- " + line).collect(Collectors.joining("\n")));
        actions.update(new ReportDocument(getText(), List.of(section)), "Scenario-audit");
    }
}
