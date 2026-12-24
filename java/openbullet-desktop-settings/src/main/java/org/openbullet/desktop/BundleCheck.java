package org.openbullet.desktop;

import javafx.application.Platform;
import javafx.stage.Stage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.DriverManager;
import java.util.Locale;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Run via the native launcher in an isolated packaging workspace, without a display server. */
final class BundleCheck {
    private BundleCheck() {}

    static void run(Path scratch) throws Exception {
        if (System.getProperty("jpackage.app-path") == null) throw new IllegalStateException("Native launcher required");
        System.setProperty("glass.platform", "Headless");
        System.setProperty("prism.order", "sw");
        var sample = scratch.resolve("release-signatures");
        if (Files.isDirectory(sample)) {
            ReleaseSignature.verify(ReleaseSignature.read(sample.resolve("subkey.asc"), 65536),
                    ReleaseSignature.read(sample.resolve("subkey.sig.asc"), 65536),
                    ReleaseSignature.read(sample.resolve("SHA256SUMS"), 65536), java.time.Instant.now());
            Files.createFile(scratch.resolve("signature-verified"));
        }
        var model = new Appearance(Files.createDirectory(scratch.resolve("data")));
        try (var db = DriverManager.getConnection("jdbc:sqlite::memory:");
             var query = db.createStatement(); var rows = query.executeQuery("SELECT 1")) {
            if (!rows.next() || rows.getInt(1) != 1) throw new IllegalStateException("SQLite unavailable");
        }
        var history = model.service().history();
        var key = java.util.UUID.randomUUID().toString().toCharArray();
        try {
            if (!history.checkpoint(key, 2).equals(history.read(key))) throw new IllegalStateException("History unavailable");
        } finally {
            java.util.Arrays.fill(key, '\0');
        }
        var releases = org.openbullet.info.ReleaseNotes.bundled().releases();
        var report = new org.openbullet.info.ReleaseExport(releases.get(1).version(), releases.getFirst().version(),
                releases.subList(0, 1));
        report.save(scratch.resolve("comparison.pdf"));
        var check = new FutureTask<Void>(() -> {
            var view = new DesktopSettings.View(model, Locale.forLanguageTag("pl"));
            var stage = new Stage();
            try {
                stage.setScene(view.scene);
                stage.show();
                if (view.scene.lookup("#diagnosticsTab") == null || view.scene.snapshot(null).getWidth() < 1)
                    throw new IllegalStateException("Desktop unavailable");
                ((javafx.scene.control.ToggleButton) view.scene.lookup("#aboutTab")).fire();
                var version = (javafx.scene.control.Label) view.scene.lookup("#aboutVersion");
                var license = (javafx.scene.control.TextArea) view.scene.lookup("#projectLicense");
                if (!version.getText().contains(System.getProperty("jpackage.app-version"))
                        || !license.getText().contains("MIT License"))
                    throw new IllegalStateException("Missing desktop metadata");
                ((javafx.scene.control.ToggleButton) view.scene.lookup("#releasesTab")).fire();
                var notes = (javafx.scene.control.TextArea) view.scene.lookup("#releaseBody");
                if (!notes.getText().startsWith("## ")) throw new IllegalStateException("Missing release notes");
                ((javafx.scene.control.CheckBox) view.scene.lookup("#releaseCompare")).fire();
                if (!notes.getText().startsWith("## ")) throw new IllegalStateException("Missing release comparison");
                ((javafx.scene.control.ToggleButton) view.scene.lookup("#reportsTab")).fire();
                if (!view.scene.lookup("#reportsExport").isDisabled())
                    throw new IllegalStateException("Expected empty report browser");
                ((javafx.scene.control.ToggleButton) view.scene.lookup("#scenariosTab")).fire();
                if (view.scenarios.validate() == null) throw new IllegalStateException("Scenario editor unavailable");
                if (view.scene.lookup("#availabilityPlot").isDisabled())
                    throw new IllegalStateException("Availability timeline unavailable");
                var scenario = scratch.resolve("scenario.json");
                org.openbullet.scenarios.ScenarioStore.saveAs(scenario, view.scenarios.validate());
                if (!org.openbullet.scenarios.ScenarioStore.read(scenario).scenario().equals(view.scenarios.validate()))
                    throw new IllegalStateException("Scenario round trip failed");
            } finally {
                stage.close();
            }
            return null;
        });
        Platform.startup(check);
        try {
            check.get(45, TimeUnit.SECONDS);
        } finally {
            Platform.exit();
        }
        Files.writeString(scratch.resolve("profile"), DesktopSettings.dataDirectory(java.util.List.of(), true,
                System.getProperty("user.home"), System.getenv()).toAbsolutePath().toString(), StandardOpenOption.CREATE_NEW);
        Files.writeString(scratch.resolve("verified"), System.getProperty("java.home"), StandardOpenOption.CREATE_NEW);
    }
}
