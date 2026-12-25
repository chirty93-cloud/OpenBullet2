package org.openbullet.desktop;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.layout.FlowPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class DesktopSettingsTest {
    @TempDir Path root;

    @BeforeAll static void start() { Platform.startup(() -> Platform.setImplicitExit(false)); }
    @AfterAll static void stop() { Platform.exit(); }

    private interface Scenario { void run(DesktopSettings.View view) throws Exception; }

    private void show(Locale language, Scenario scenario) throws Exception {
        var task = new FutureTask<Void>(() -> {
            var view = new DesktopSettings.View(new Appearance(root), language);
            var stage = new Stage();
            try {
                stage.setScene(view.scene);
                stage.show();
                scenario.run(view);
            } finally {
                stage.close();
            }
            return null;
        });
        Platform.runLater(task);
        task.get(30, TimeUnit.SECONDS);
    }

    @Test void selectsPreviewsSavesAndReloads() throws Exception {
        Files.writeString(Files.createDirectory(root.resolve("Themes")).resolve("Ocean.css"),
                ":root { --surface-ground:#0b2941; --primary-color:#377ddc; }");
        show(Locale.forLanguageTag("pl"), view -> {
            var scene = view.scene;
            var save = (Button) scene.lookup("#save");
            assertEquals("Zapisz ustawienia", save.getText());
            assertTrue(save.isDisabled());
            assertEquals(18, ((FlowPane) scene.lookup("#colors")).getChildren().size());
            var themes = (ComboBox<?>) scene.lookup("#themes");
            themes.getSelectionModel().selectFirst();
            assertTrue(scene.lookup("#sample").getStyle().contains("#0B2941FF"));
            var wrap = (CheckBox) scene.lookup("#wrap");
            wrap.fire();
            save.fire();
            assertEquals("Ocean", new Appearance(root).load().theme());
            wrap.fire();
            scene.getAccelerators().get(new KeyCodeCombination(KeyCode.F5)).run();
            assertTrue(wrap.isSelected());
            assertTrue(save.isDisabled());
        });
    }

    @Test void enlargedTextAndKeyboardNavigation() throws Exception {
        Files.writeString(Files.createDirectory(root.resolve("Themes")).resolve("Sky.css"), "");
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            scene.getRoot().setStyle("-fx-font-size: 19px;");
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var reload = (Button) scene.lookup("#reload");
            reload.requestFocus();
            reload.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
                    "", "", KeyCode.TAB, false, false, false, false));
            assertEquals(scene.lookup("#themes"), scene.getFocusOwner());
            assertTrue(((CheckBox) scene.lookup("#wrap")).isFocusTraversable());
            assertTrue(scene.lookup("#sample").getBoundsInParent().getWidth() > 0);
        });
    }

    @Test void recoversFromInvalidSettingsAfterReload() throws Exception {
        var document = Files.writeString(root.resolve("OpenBulletSettings.json"), "{");
        show(Locale.ENGLISH, view -> {
            assertTrue(view.scene.lookup("#wrap").isDisabled());
            Files.delete(document);
            var reload = (Button) view.scene.lookup("#reload");
            assertEquals("Reload", reload.getText());
            reload.fire();
            assertFalse(view.scene.lookup("#wrap").isDisabled());
            assertTrue(view.scene.lookup("#themes").isDisabled());
        });
    }

    @Test void validatesBeforeSavingAndKeepsUnknownChannel() throws Exception {
        var file = Files.writeString(root.resolve("OpenBulletSettings.json"),
                "{\"GeneralSettings\":{\"UpdateChannel\":71,\"Other\":42}}");
        show(Locale.forLanguageTag("pl"), view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#generalTab")).fire();
            var culture = (TextField) scene.lookup("#culture");
            var save = (Button) scene.lookup("#saveGeneral");
            assertTrue(save.isDisabled());
            for (String invalid : new String[]{"", "pl_PL", "pl-", "  ", "x-test"}) {
                culture.setText(invalid);
                assertTrue(scene.lookup("#validation").isVisible());
                assertTrue(save.isDisabled());
                save.fire();
                assertFalse(Files.exists(root.resolve("LocalPreferences.bak.json")));
            }
            culture.setText("pl-PL");
            assertFalse(scene.lookup("#validation").isVisible());
            assertFalse(save.isDisabled());
            save.fire();
            var prefs = new Appearance(root).load().preferences();
            assertEquals("pl-PL", prefs.culture());
            assertEquals(71, prefs.updateChannelCode());
            assertTrue(Files.readString(file).contains("\"Other\":42"));
            assertTrue(Files.exists(root.resolve("LocalPreferences.bak.json")));
        });
    }

    @Test void defaultsRequireSaveAndReloadDiscardsOnlyActiveDraft() throws Exception {
        Files.writeString(root.resolve("OpenBulletSettings.json"),
                "{\"GeneralSettings\":{\"Culture\":\"fr\",\"WarnConfigNotSaved\":false,"
                        + "\"WarnDangerousConfig\":false,\"UpdateChannel\":2}}");
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            var model = new Appearance(root);
            var prior = model.load();
            ((CheckBox) scene.lookup("#wrap")).fire();
            ((ToggleButton) scene.lookup("#generalTab")).fire();
            var defaults = (Button) scene.lookup("#defaults");
            defaults.fire();
            var culture = (TextField) scene.lookup("#culture");
            assertEquals("en", culture.getText());
            assertEquals(prior.preferences(), model.load().preferences());
            ((Button) scene.lookup("#reload")).fire();
            assertEquals("fr", culture.getText());
            defaults.fire();
            scene.getAccelerators().get(new KeyCodeCombination(KeyCode.S,
                    javafx.scene.input.KeyCombination.SHORTCUT_DOWN)).run();
            var after = model.load();
            assertEquals(new org.openbullet.settings.SettingsMigration.LocalPreferences("en", true, true, 0),
                    after.preferences());
            assertEquals(prior.desktop(), after.desktop());
            ((ToggleButton) scene.lookup("#appearanceTab")).fire();
            var save = (Button) scene.lookup("#save");
            assertFalse(save.isDisabled());
            save.fire();
            assertEquals(after.preferences(), model.load().preferences());
            assertNotEquals(prior.desktop().wordWrap(), model.load().desktop().wordWrap());
        });
    }

    @Test void retainsDraftAcrossTabsAndRejectsStaleWrite() throws Exception {
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            var tab = (ToggleButton) scene.lookup("#generalTab");
            tab.fire();
            tab.fire();
            assertTrue(tab.isSelected());
            ((ComboBox<?>) scene.lookup("#channel")).getSelectionModel().select(1);
            ((CheckBox) scene.lookup("#warnUnsaved")).fire();
            ((ToggleButton) scene.lookup("#appearanceTab")).fire();
            tab.fire();
            assertEquals(1, ((ComboBox<?>) scene.lookup("#channel")).getSelectionModel().getSelectedIndex());
            assertFalse(((CheckBox) scene.lookup("#warnUnsaved")).isSelected());
            var file = Files.writeString(root.resolve("OpenBulletSettings.json"),
                    "{\"GeneralSettings\":{\"Culture\":\"it\"}}");
            ((Button) scene.lookup("#saveGeneral")).fire();
            assertEquals("it", new Appearance(root).load().preferences().culture());
            assertFalse(Files.exists(root.resolve("LocalPreferences.bak.json")));
            Files.writeString(file, "{");
            ((Button) scene.lookup("#reload")).fire();
            assertTrue(scene.lookup("#saveGeneral").isDisabled());
            Files.delete(file);
            ((Button) scene.lookup("#reload")).fire();
            assertFalse(scene.lookup("#culture").isDisabled());
        });
    }

    @Test void savesChannelAndWarningsWithoutExpandingUnchangedFields() throws Exception {
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#generalTab")).fire();
            var channel = (ComboBox<?>) scene.lookup("#channel");
            var save = (Button) scene.lookup("#saveGeneral");
            ((CheckBox) scene.lookup("#warnDangerous")).fire();
            channel.getSelectionModel().clearSelection();
            assertTrue(save.isDisabled());
            assertTrue(scene.lookup("#validation").isVisible());
            channel.getSelectionModel().select(1);
            save.fire();
            var prefs = new Appearance(root).load().preferences();
            assertFalse(prefs.warnDangerousConfig());
            assertEquals(1, prefs.updateChannelCode());
            String json = Files.readString(root.resolve("OpenBulletSettings.json"));
            assertFalse(json.contains("Culture"));
            assertFalse(json.contains("WarnConfigNotSaved"));
        });
    }

    @Test void editsLiveAndStagesDesktopRollback() throws Exception {
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            var model = new Appearance(root);
            var picker = (javafx.scene.control.ColorPicker) scene.lookup("#colorBackgroundMain");
            picker.setValue(javafx.scene.paint.Color.web("#12345680"));
            picker.fireEvent(new javafx.event.ActionEvent());
            assertTrue(scene.lookup("#sample").getStyle().contains("#12345680"));
            assertFalse(Files.exists(root.resolve("OpenBulletSettings.json")));
            var save = (Button) scene.lookup("#save");
            save.fire();
            assertEquals("#80123456", model.load().desktop().colors().get("BackgroundMain"));
            ((Button) scene.lookup("#restoreDesktop")).fire();
            assertTrue(scene.lookup("#sample").getStyle().contains("#222222FF"));
            assertEquals("#80123456", model.load().desktop().colors().get("BackgroundMain"));
            save.fire();
            assertEquals("#222222FF", model.palette(model.load(), null).colors().get("BackgroundMain"));
            assertEquals("#80123456", model.service().savedDesktop().colors().get("BackgroundMain"));
        });
    }

    @Test void stagesPreferenceBackupAndAllowsCancel() throws Exception {
        var service = new Appearance(root).service();
        service.updatePreferences("{\"Culture\":\"pl\"}");
        service.createPreferencesBackup();
        assertEquals("pl", service.savedPreferences().culture());
        service.updatePreferences("{\"Culture\":\"fr\"}");
        show(Locale.forLanguageTag("pl"), view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#generalTab")).fire();
            var load = (Button) scene.lookup("#restoreGeneral");
            var culture = (TextField) scene.lookup("#culture");
            load.fire();
            assertEquals("pl", culture.getText());
            assertEquals("fr", service.load().localPreferences().culture());
            ((Button) scene.lookup("#reload")).fire();
            assertEquals("fr", culture.getText());
            load.fire();
            ((Button) scene.lookup("#saveGeneral")).fire();
            assertEquals("pl", service.load().localPreferences().culture());
            assertEquals("fr", service.savedPreferences().culture());
        });
    }

    @Test void copiesCssIntoDraftWithoutEditingThemeFile() throws Exception {
        var path = Files.writeString(Files.createDirectory(root.resolve("Themes")).resolve("Sky.css"),
                ":root { --background-main:#905; --primary-color:#123; }");
        String css = Files.readString(path);
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            ((ComboBox<?>) scene.lookup("#themes")).getSelectionModel().selectFirst();
            var apply = (Button) scene.lookup("#applyPalette");
            assertFalse(apply.isDisabled());
            apply.fire();
            assertTrue(apply.isDisabled());
            assertFalse(Files.exists(root.resolve("OpenBulletSettings.json")));
            ((Button) scene.lookup("#save")).fire();
            var colors = new Appearance(root).load().desktop().colors();
            assertEquals("#FF990055", colors.get("BackgroundMain"));
            assertEquals("#FF112233", colors.get("PrimaryButton"));
            assertEquals(css, Files.readString(path));
            ((Button) scene.lookup("#restoreDesktop")).fire();
            ((Button) scene.lookup("#save")).fire();
            assertEquals("Default", new Appearance(root).load().theme());
        });
    }

    private static void waitForWorker(javafx.scene.Node input) {
        assertTrue(input.isDisabled());
        Object loop = new Object();
        javafx.beans.value.ChangeListener<Boolean> listener = (o, old, disabled) -> {
            if (!disabled) Platform.runLater(() -> Platform.exitNestedEventLoop(loop, null));
        };
        input.disabledProperty().addListener(listener);
        Platform.enterNestedEventLoop(loop);
        input.disabledProperty().removeListener(listener);
    }

    @Test void createsLocksAndAuthenticatesHistory() throws Exception {
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            var tab = (ToggleButton) scene.lookup("#historyTab");
            tab.fire();
            var password = (TextField) scene.lookup("#historyPassword");
            var repeat = (TextField) scene.lookup("#repeatPassword");
            var checkpoint = (Button) scene.lookup("#checkpoint");
            password.setText("test secret");
            repeat.setText("different");
            checkpoint.fire();
            assertFalse(new Appearance(root).service().history().exists());
            repeat.setText("test secret");
            checkpoint.fire();
            waitForWorker(password);
            assertTrue(password.getText().isEmpty());
            assertTrue(repeat.getText().isEmpty());
            var source = (ComboBox<?>) scene.lookup("#source");
            assertEquals(1, source.getItems().size());
            ((ToggleButton) scene.lookup("#generalTab")).fire();
            assertNull(source.getValue());
            assertTrue(source.getItems().isEmpty());
            assertTrue(scene.lookup("#createBackup").isDisabled());
            tab.fire();
            password.setText("wrong");
            ((Button) scene.lookup("#unlock")).fire();
            waitForWorker(password);
            assertTrue(source.getItems().isEmpty());
            assertTrue(checkpoint.isDisabled());
        });
    }

    @Test void comparesVersionsAndStagesOnlyCheckedFieldsAcrossForms() throws Exception {
        var file = Files.writeString(root.resolve("OpenBulletSettings.json"),
                "{\"GeneralSettings\":{\"Culture\":\"pl\",\"WarnDangerousConfig\":false},"
                        + "\"CustomizationSettings\":{\"WordWrap\":true}}");
        var history = new Appearance(root).service().history();
        history.checkpoint("secret".toCharArray(), 3);
        Files.writeString(file, "{\"GeneralSettings\":{}}");
        history.checkpoint("secret".toCharArray(), 3);
        show(Locale.forLanguageTag("pl"), view -> {
            var scene = view.scene;
            var general = (ToggleButton) scene.lookup("#generalTab");
            general.fire();
            ((CheckBox) scene.lookup("#warnUnsaved")).fire();
            ((ToggleButton) scene.lookup("#historyTab")).fire();
            var password = (TextField) scene.lookup("#historyPassword");
            password.setText("secret");
            ((Button) scene.lookup("#unlock")).fire();
            waitForWorker(password);
            ((ComboBox<?>) scene.lookup("#source")).getSelectionModel().select(1);
            var baseline = (ComboBox<?>) scene.lookup("#baseline");
            baseline.getSelectionModel().select(1);
            assertTrue(scene.lookup("#selectCulture").isDisabled());
            baseline.getSelectionModel().selectFirst();
            ((CheckBox) scene.lookup("#selectCulture")).fire();
            ((CheckBox) scene.lookup("#selectWordWrap")).fire();
            ((Button) scene.lookup("#stage")).fire();
            general.fire();
            assertEquals("pl", ((TextField) scene.lookup("#culture")).getText());
            assertFalse(((CheckBox) scene.lookup("#warnUnsaved")).isSelected());
            assertTrue(((CheckBox) scene.lookup("#warnDangerous")).isSelected());
            ((ToggleButton) scene.lookup("#appearanceTab")).fire();
            assertTrue(((CheckBox) scene.lookup("#wrap")).isSelected());
            assertEquals("{\"GeneralSettings\":{}}", Files.readString(file));
        });
    }

    @Test void protectedSaveRequiresPasswordAndKeepsDraftOnFailure() throws Exception {
        var model = new Appearance(root);
        model.service().history().checkpoint("secret".toCharArray(), 3);
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            ((CheckBox) scene.lookup("#wrap")).fire();
            var save = (Button) scene.lookup("#save");
            for (String password : new String[]{"wrong", "secret"}) {
                Platform.runLater(() -> {
                    var dialog = javafx.stage.Window.getWindows().stream()
                            .filter(w -> w.getScene() != null && w.getScene().lookup("#savePassword") != null)
                            .findFirst().orElseThrow().getScene();
                    ((TextField) dialog.lookup("#savePassword")).setText(password);
                    var pane = (javafx.scene.control.DialogPane) dialog.getRoot();
                    ((Button) pane.lookupButton(javafx.scene.control.ButtonType.OK)).fire();
                });
                save.fire();
                assertEquals(password.equals("secret"), model.load().desktop().wordWrap());
                assertEquals(password.equals("secret"), save.isDisabled());
            }
            assertFalse(Files.exists(root.resolve("CustomizationSettings.desktop.bak.json")));
        });
    }

    @Test void rotatesPasswordFromHistoryTabAndClearsInputs() throws Exception {
        var history = new Appearance(root).service().history();
        var original = history.checkpoint("original".toCharArray(), 3);
        show(Locale.forLanguageTag("pl"), view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#historyTab")).fire();
            var password = (TextField) scene.lookup("#historyPassword");
            password.setText("original");
            Platform.runLater(() -> {
                var dialog = javafx.stage.Window.getWindows().stream()
                        .filter(w -> w.getScene() != null && w.getScene().lookup("#archiveSecret") != null)
                        .findFirst().orElseThrow().getScene();
                ((TextField) dialog.lookup("#archiveSecret")).setText("replacement");
                ((TextField) dialog.lookup("#archiveRepeat")).setText("replacement");
                var pane = (javafx.scene.control.DialogPane) dialog.getRoot();
                ((Button) pane.lookupButton(javafx.scene.control.ButtonType.OK)).fire();
            });
            ((Button) scene.lookup("#changePassword")).fire();
            waitForWorker(password);
            assertTrue(password.getText().isEmpty());
            assertEquals(1, ((ComboBox<?>) scene.lookup("#source")).getItems().size());
            assertFalse(scene.lookup("#exportArchive").isDisabled());
            assertFalse(scene.lookup("#importArchive").isDisabled());
        });
        assertEquals(original, history.read("replacement".toCharArray()));
    }

    @Test void sidebarRetainsDraftAndDisablesSaveOutsideForms() throws Exception {
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            var wrap = (CheckBox) scene.lookup("#wrap");
            wrap.fire();
            scene.getAccelerators().get(new KeyCodeCombination(KeyCode.DIGIT4,
                    javafx.scene.input.KeyCombination.ALT_DOWN)).run();
            var run = scene.lookup("#runChecks");
            waitForWorker(run);
            assertTrue(((javafx.scene.control.Label) scene.lookup("#databaseCheck")).getText().contains("OpenBullet.db"));
            assertNull(scene.lookup("#wrap"));
            scene.getAccelerators().get(new KeyCodeCombination(KeyCode.S,
                    javafx.scene.input.KeyCombination.SHORTCUT_DOWN)).run();
            ((ToggleButton) scene.lookup("#appearanceTab")).fire();
            assertSame(wrap, scene.lookup("#wrap"));
            assertTrue(wrap.isSelected());
            try (var files = Files.list(root)) { assertEquals(0, files.count()); }
        });
    }

    @Test void errorBannerRedactsFailuresAndSupportsDismissal() throws Exception {
        show(Locale.ENGLISH, view -> {
            var errors = view.shell.errors;
            var message = (javafx.scene.control.Label) view.scene.lookup("#appError");
            errors.guard(() -> { throw new IllegalStateException("private file and query"); });
            assertTrue(errors.banner.isVisible());
            assertFalse(message.getText().contains("private"));
            errors.report(new java.sql.SQLException("SELECT private"));
            assertTrue(message.getText().contains("SQLite"));
            assertFalse(message.getText().contains("SELECT"));
            ((Button) view.scene.lookup("#dismissError")).fire();
            assertFalse(errors.banner.isVisible());
            assertTrue(message.getText().isEmpty());
        });
    }

    @Test void failedDatabaseCheckDoesNotHideSettingsOrFollowNavigation() throws Exception {
        var db = Files.writeString(root.resolve("OpenBullet.db"), "damaged");
        var reference = Files.writeString(root.resolve("private.db"), "broken");
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            var tab = (ToggleButton) scene.lookup("#diagnosticsTab");
            tab.fire();
            var run = scene.lookup("#runChecks");
            waitForWorker(run);
            view.diagnostics.selectReference(reference);
            ((ToggleButton) scene.lookup("#generalTab")).fire();
            assertFalse(view.shell.errors.banner.isVisible());
            tab.fire();
            waitForWorker(run);
            assertTrue(view.shell.errors.banner.isVisible());
            assertFalse(((javafx.scene.control.Label) scene.lookup("#appError")).getText().contains("private"));
            assertTrue(((javafx.scene.control.Label) scene.lookup("#settingsCheck")).getText().contains("defaults"));
            ((Button) scene.lookup("#forgetReference")).fire();
            waitForWorker(run);
            assertFalse(view.shell.errors.banner.isVisible());
            assertEquals("damaged", Files.readString(db));
        });
    }

    @Test void readOnlyDiagnosticsReportIndependentDatabaseAndJsonResults() throws Exception {
        var model = new Appearance(root);
        var db = root.resolve("OpenBullet.db");
        var reference = root.resolve("reference.db");
        try (var connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + db);
             var sql = connection.createStatement()) {
            for (var table : java.util.List.of("Guests", "Hits", "Jobs", "Proxies", "ProxyGroups", "Records", "Wordlists"))
                sql.execute("CREATE TABLE " + table + " (Id INTEGER PRIMARY KEY)");
        }
        Files.copy(db, reference);
        Files.writeString(root.resolve("OpenBulletSettings.json"), "{");
        var original = Files.readAllBytes(db);
        assertEquals("invalidReference", DiagnosticsView.inspect(model, db).database());
        var result = DiagnosticsView.inspect(model, reference);
        assertEquals("invalid", result.settings());
        assertTrue(result.report().valid());
        assertEquals(7, result.report().tablesChecked());
        assertArrayEquals(original, Files.readAllBytes(db));
        try (var connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + db);
             var sql = connection.createStatement()) {
            sql.execute("INSERT INTO Guests VALUES(2147483648)");
        }
        assertEquals(1, DiagnosticsView.inspect(model, reference).report().invalidIds());
    }

    @Test void packagedLauncherUsesProfileUnlessDirectoryIsExplicit() {
        var empty = java.util.List.<String>of();
        var env = java.util.Map.of("LOCALAPPDATA", root.toString(), "XDG_DATA_HOME", root.toString());
        String profile = java.io.File.separatorChar == '\\' ? "OpenBulletDesktopData/UserData" : "OpenBulletDesktop/UserData";
        assertEquals(root.resolve(profile),
                DesktopSettings.dataDirectory(empty, true, "ignored", env));
        assertEquals(Path.of("UserData"), DesktopSettings.dataDirectory(empty, false, "ignored", env));
        assertEquals(root, DesktopSettings.dataDirectory(java.util.List.of(root.toString()), true, "ignored", env));
        var fallback = DesktopSettings.dataDirectory(empty, true, root.toString(),
                java.util.Map.of("LOCALAPPDATA", "relative", "XDG_DATA_HOME", "relative"));
        assertTrue(fallback.startsWith(root));
        assertTrue(fallback.endsWith(profile));
    }

    @Test void updatesTabProtectsActionsUntilACopyIsSelected() throws Exception {
        show(Locale.forLanguageTag("pl"), view -> {
            var tab = (ToggleButton) view.scene.lookup("#updatesTab");
            assertEquals("Aktualizacje", tab.getText());
            tab.fire();
            for (String id : java.util.List.of("updateEvents", "updateStorage", "autoRetention",
                    "backupDays", "backupCount", "backupMiB", "saveRetention", "trustedKeys", "addTrust"))
                assertNotNull(view.scene.lookup("#" + id));
            assertTrue(view.scene.lookup("#rotateTrust").isDisabled());
            assertTrue(view.scene.lookup("#retireTrust").isDisabled());
            for (String id : java.util.List.of("checkBackup", "removeBackup", "rollbackBackup"))
                assertTrue(view.scene.lookup("#" + id).isDisabled());
        });
    }

    @Test void aboutShowsLocalMetadataAndReadOnlyLicense() throws Exception {
        show(Locale.forLanguageTag("pl"), view -> {
            assertEquals("O programie", ((ToggleButton) view.scene.lookup("#aboutTab")).getText());
            view.scene.getAccelerators().get(new KeyCodeCombination(KeyCode.DIGIT6,
                    javafx.scene.input.KeyCombination.ALT_DOWN)).run();
            var license = (javafx.scene.control.TextArea) view.scene.lookup("#projectLicense");
            assertFalse(license.isEditable());
            assertEquals(org.openbullet.info.ApplicationInfo.license().replace("\r", ""), license.getText());
            var version = (javafx.scene.control.Label) view.scene.lookup("#aboutVersion");
            assertTrue(version.getText().contains(org.openbullet.info.ApplicationInfo.buildVersion()));
            assertTrue(version.getText().contains(Runtime.version().toString()));
        });
    }

    @Test void releaseHistoryFiltersAndSelectsBundledMarkdown() throws Exception {
        show(Locale.forLanguageTag("pl"), view -> {
            assertEquals("Historia zmian", ((ToggleButton) view.scene.lookup("#releasesTab")).getText());
            view.scene.getAccelerators().get(new KeyCodeCombination(KeyCode.DIGIT7,
                    javafx.scene.input.KeyCombination.ALT_DOWN)).run();
            var body = (javafx.scene.control.TextArea) view.scene.lookup("#releaseBody");
            var versions = (ComboBox<?>) view.scene.lookup("#releaseVersions");
            var query = (TextField) view.scene.lookup("#releaseSearch");
            var releases = org.openbullet.info.ReleaseNotes.bundled().releases();
            assertFalse(body.isEditable());
            assertEquals(releases.getFirst().markdown().replace("\r", ""), body.getText());
            versions.getSelectionModel().selectLast();
            assertEquals(releases.getLast().markdown().replace("\r", ""), body.getText());
            query.setText("unmatched-query-123456");
            assertTrue(versions.isDisabled());
            assertTrue(body.getText().isEmpty());
            query.setText("2024-07-01");
            assertEquals(2, versions.getItems().size());
            assertTrue(body.getText().startsWith("## 0.3.0 "));
            query.clear();
            assertEquals(releases.size(), versions.getItems().size());
        });
    }

    @Test void releaseComparisonFiltersWithinBoundsAndClearsInvalidResults() throws Exception {
        show(Locale.forLanguageTag("pl"), view -> {
            ((ToggleButton) view.scene.lookup("#releasesTab")).fire();
            var compare = (CheckBox) view.scene.lookup("#releaseCompare");
            var from = (ComboBox<?>) view.scene.lookup("#releaseFrom");
            var to = (ComboBox<?>) view.scene.lookup("#releaseTo");
            var body = (javafx.scene.control.TextArea) view.scene.lookup("#releaseBody");
            var status = (javafx.scene.control.Label) view.scene.lookup("#releaseStatus");
            var query = (TextField) view.scene.lookup("#releaseSearch");
            compare.fire();
            from.getSelectionModel().select(from.getItems().indexOf("0.2.5"));
            to.getSelectionModel().select(to.getItems().indexOf("0.3.1"));
            assertEquals(2, body.getText().lines().filter(line -> line.startsWith("## ")).count());
            query.setText("2024-07-01");
            assertTrue(body.getText().startsWith("## 0.3.0 "));
            assertFalse(body.getText().contains("## 0.2.5 "));
            view.scene.getAccelerators().get(new KeyCodeCombination(KeyCode.F5)).run();
            assertEquals("0.2.5", from.getValue());
            assertEquals("0.3.1", to.getValue());
            assertTrue(body.getText().startsWith("## 0.3.0 "));
            query.clear();
            to.getSelectionModel().select(to.getItems().indexOf("0.2.5"));
            assertTrue(body.getText().isEmpty());
            assertTrue(status.getText().contains("Brak zmian"));
            to.getSelectionModel().selectLast();
            assertTrue(body.getText().isEmpty());
            assertTrue(status.getText().contains("wcześniejszą"));
            compare.fire();
            assertTrue(body.getText().startsWith("## "));
        });
    }

    @Test void exportSnapshotsVisibleComparisonBeforeFilterChanges() throws Exception {
        var target = root.resolve("report.md");
        var saved = new java.util.concurrent.CompletableFuture<java.util.concurrent.Future<Void>>();
        show(Locale.ENGLISH, view -> {
            var releases = new ReleaseNotesView(java.util.ResourceBundle.getBundle("desktop", Locale.ENGLISH));
            releases.enter();
            var page = releases.page;
            ((CheckBox) page.lookup("#releaseCompare")).fire();
            var button = (Button) page.lookup("#releaseExport");
            assertFalse(button.isDisabled());
            String content = ((javafx.scene.control.TextArea) page.lookup("#releaseBody")).getText();
            Files.writeString(root.resolve("expected"), content);
            saved.complete(releases.save(target));
            ((TextField) page.lookup("#releaseSearch")).setText("no-such-release-999");
            assertTrue(button.isDisabled());
        });
        saved.get().get(15, TimeUnit.SECONDS);
        assertEquals(Files.readString(root.resolve("expected")), Files.readString(target).replace("\r", "").stripTrailing());
    }

    @Test void diagnosticExportOmitsReferenceAndResetsWhenSelectionChanges() throws Exception {
        var db = root.resolve("OpenBullet.db");
        var reference = root.resolve("private-reference.db");
        try (var connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + db);
             var sql = connection.createStatement()) {
            for (var name : java.util.List.of("Guests", "Hits", "Jobs", "Proxies", "ProxyGroups", "Records", "Wordlists"))
                sql.execute("CREATE TABLE " + name + " (Id INTEGER PRIMARY KEY)");
        }
        Files.copy(db, reference);
        var target = root.resolve("diagnostics.md");
        var saved = new java.util.concurrent.CompletableFuture<java.util.concurrent.Future<Void>>();
        show(Locale.forLanguageTag("pl"), view -> {
            ((ToggleButton) view.scene.lookup("#diagnosticsTab")).fire();
            var run = view.scene.lookup("#runChecks");
            waitForWorker(run);
            assertFalse(view.scene.lookup("#diagnosticsExport").isDisabled());
            assertTrue(view.scene.lookup("#integrityExport").isDisabled());
            view.diagnostics.selectReference(reference);
            waitForWorker(run);
            assertFalse(view.scene.lookup("#integrityExport").isDisabled());
            saved.complete(view.diagnostics.diagnosticsExport.save(target));
            view.diagnostics.selectReference(null);
            assertTrue(view.scene.lookup("#integrityExport").isDisabled());
            waitForWorker(run);
        });
        saved.get().get(15, TimeUnit.SECONDS);
        String content = Files.readString(target);
        assertTrue(content.contains("Ustawienia lokalne") && content.contains("Błędne identyfikatory: 0"));
        assertFalse(content.contains("private") || content.contains(root.toString()));
    }

    private void archiveMeasurement(int invalid) throws Exception {
        var report = com.google.gson.JsonParser.parseString("""
                {"command":"report","host":"WEB","valid":%s,"config":{"status":"passed"},
                 "diagnose":{"status":"passed","tablesChecked":7,"invalidIds":0,"foreignKeyViolations":0},
                 "integrity":{"status":"%s","tablesChecked":7,"invalidIds":%d,"foreignKeyViolations":0},
                 "private":"private-value"}
                """.formatted(invalid == 0, invalid == 0 ? "passed" : "failed", invalid)).getAsJsonObject();
        org.openbullet.reporting.ReportHistory.append(root.resolve("archive"), report, 10);
    }

    @Test void reportBrowserComparesFilteredHistoryAndExportsSnapshot() throws Exception {
        archiveMeasurement(0);
        archiveMeasurement(3);
        archiveMeasurement(1);
        var target = root.resolve("comparison.md");
        var saved = new java.util.concurrent.CompletableFuture<java.util.concurrent.Future<Void>>();
        show(Locale.forLanguageTag("pl"), view -> {
            var scene = view.scene;
            scene.getAccelerators().get(new KeyCodeCombination(KeyCode.DIGIT8,
                    javafx.scene.input.KeyCombination.ALT_DOWN)).run();
            view.reports.open(root.resolve("archive"));
            waitForWorker(scene.lookup("#reportsOpen"));
            var list = (javafx.scene.control.ListView<?>) scene.lookup("#reportsHistory");
            var preview = (javafx.scene.control.TextArea) scene.lookup("#reportsPreview");
            assertFalse(preview.isEditable());
            assertEquals(3, list.getItems().size());
            assertTrue(preview.getText().startsWith("## #3 "));
            assertFalse(preview.getText().contains("private"));
            var filter = (ComboBox<?>) scene.lookup("#reportsFilter");
            filter.getSelectionModel().select(filter.getItems().indexOf("Poprawa"));
            assertEquals(1, list.getItems().size());
            ((CheckBox) scene.lookup("#reportsCompare")).fire();
            assertTrue(preview.getText().contains("Błędne identyfikatory: -2"));
            ((ComboBox<?>) scene.lookup("#reportsEarlier")).getSelectionModel().selectLast();
            assertTrue(preview.getText().contains("Regresja"));
            saved.complete(view.reports.actions.save(target));
            ((TextField) scene.lookup("#reportsQuery")).setText("no match");
            assertTrue(preview.getText().isEmpty());
            assertTrue(scene.lookup("#reportsExport").isDisabled());
        });
        saved.get().get(15, TimeUnit.SECONDS);
        String markdown = Files.readString(target);
        assertTrue(markdown.contains("#1 → #3") && markdown.contains("Błędne identyfikatory: +1"));
        assertFalse(markdown.contains("private"));
    }

    @Test void reportRefreshClearsStalePreviewOnChecksumFailure() throws Exception {
        archiveMeasurement(0);
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#reportsTab")).fire();
            var folder = root.resolve("archive");
            view.reports.open(folder);
            waitForWorker(scene.lookup("#reportsOpen"));
            assertFalse(scene.lookup("#reportsExport").isDisabled());
            Files.writeString(folder.resolve(".history.sha256"), "damaged");
            scene.getAccelerators().get(new KeyCodeCombination(KeyCode.F5)).run();
            waitForWorker(scene.lookup("#reportsOpen"));
            assertTrue(scene.lookup("#reportsExport").isDisabled());
            assertTrue(((javafx.scene.control.TextArea) scene.lookup("#reportsPreview")).getText().isEmpty());
            assertTrue(((javafx.scene.control.Label) scene.lookup("#reportsStatus")).getText().contains("Cannot verify"));
        });
    }

    @Test void chartsSelectReportsAndSummaryUsesFilteredSnapshot() throws Exception {
        archiveMeasurement(0);
        archiveMeasurement(4);
        archiveMeasurement(2);
        var target = root.resolve("summary.html");
        var saved = new java.util.concurrent.CompletableFuture<java.util.concurrent.Future<Void>>();
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#reportsTab")).fire();
            view.reports.open(root.resolve("archive"));
            waitForWorker(scene.lookup("#reportsOpen"));
            var totals = (javafx.scene.control.Label) scene.lookup("#reportsTotals");
            assertTrue(totals.getText().contains("Reports: 3") && totals.getText().contains("Regressions: 1"));
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var plot = (javafx.scene.canvas.Canvas) scene.lookup("#reportsIds");
            assertTrue(plot.getWidth() > 50);
            plot.getOnMouseClicked().handle(new javafx.scene.input.MouseEvent(
                    javafx.scene.input.MouseEvent.MOUSE_CLICKED, 25, 30, 25, 30, javafx.scene.input.MouseButton.PRIMARY,
                    1, false, false, false, false, false, false, false, false, false, true, null));
            assertTrue(((javafx.scene.control.TextArea) scene.lookup("#reportsPreview")).getText().startsWith("## #1 "));
            var filter = (ComboBox<?>) scene.lookup("#reportsFilter");
            filter.getSelectionModel().select(filter.getItems().indexOf("Failed"));
            assertTrue(totals.getText().contains("Reports: 2"));
            saved.complete(view.reports.trends.actions.save(target));
            ((TextField) scene.lookup("#reportsQuery")).setText("no match");
            assertTrue(scene.lookup("#reportsSummaryExport").isDisabled());
        });
        saved.get().get(15, TimeUnit.SECONDS);
        String html = Files.readString(target);
        assertTrue(html.contains("Average 3.00") && html.contains("Peak 4"));
        assertTrue(html.contains("#2") && html.contains("#3") && !html.contains("#1 "));
        assertFalse(html.contains("private"));
        assertEquals(2, html.split("<svg ").length - 1);
    }

    @Test void utcRangeIsInclusiveAndRejectsReversedDates() throws Exception {
        archiveMeasurement(1);
        var archive = root.resolve("archive");
        var day = org.openbullet.reporting.ReportHistory.browse(archive).getFirst()
                .recordedAt().atZone(java.time.ZoneOffset.UTC).toLocalDate();
        show(Locale.forLanguageTag("pl"), view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#reportsTab")).fire();
            view.reports.open(archive);
            waitForWorker(scene.lookup("#reportsOpen"));
            var from = (javafx.scene.control.DatePicker) scene.lookup("#reportsFrom");
            var to = (javafx.scene.control.DatePicker) scene.lookup("#reportsTo");
            var export = scene.lookup("#reportsSummaryExport");
            from.setValue(day);
            to.setValue(day);
            assertFalse(export.isDisabled());
            from.setValue(day.plusDays(1));
            assertTrue(export.isDisabled());
            assertTrue(((javafx.scene.control.Label) scene.lookup("#reportsStatus")).getText().contains("Data początkowa"));
            to.setValue(null);
            assertTrue(export.isDisabled());
            from.setValue(null);
            assertFalse(export.isDisabled());
        });
    }

    @Test void scenarioEditorPreservesDraftAndValidatesEachReading() throws Exception {
        show(Locale.forLanguageTag("pl"), view -> {
            var scene = view.scene;
            scene.getAccelerators().get(new KeyCodeCombination(KeyCode.DIGIT9,
                    javafx.scene.input.KeyCombination.ALT_DOWN)).run();
            var readings = (javafx.scene.control.TextArea) scene.lookup("#scenarioReadings");
            var status = (javafx.scene.control.Label) scene.lookup("#scenarioStatus");
            var preview = (javafx.scene.control.Label) scene.lookup("#scenarioPreview");
            assertTrue(preview.getText().contains("W limicie"));
            readings.setText("0 AVAILABLE\n0 UNKNOWN");
            view.scenarios.save(root.resolve("invalid.json"));
            assertFalse(Files.exists(root.resolve("invalid.json")));
            assertTrue(status.getText().contains("wierszu 2"));
            assertTrue(preview.getText().isEmpty());
            ((ToggleButton) scene.lookup("#generalTab")).fire();
            ((ToggleButton) scene.lookup("#scenariosTab")).fire();
            assertEquals("0 AVAILABLE\n0 UNKNOWN", readings.getText());
            readings.setText("0 UNAVAILABLE");
            scene.getAccelerators().get(new KeyCodeCombination(KeyCode.F5)).run();
            assertTrue(preview.getText().contains("Przekroczony limit"));
        });
    }

    @Test void scenarioFileRoundTripAndFailedImportKeepEditorContents() throws Exception {
        show(Locale.ENGLISH, view -> {
            ((ToggleButton) view.scene.lookup("#scenariosTab")).fire();
            var readings = (javafx.scene.control.TextArea) view.scene.lookup("#scenarioReadings");
            var status = (javafx.scene.control.Label) view.scene.lookup("#scenarioStatus");
            var target = root.resolve("Łódź.json");
            var editor = view.scenarios;
            readings.setText("0.001 UNKNOWN");
            editor.save(target);
            waitForWorker(editor.page);
            assertTrue(status.getText().contains("Saved JSON v2"));
            readings.clear();
            editor.open(target);
            waitForWorker(editor.page);
            assertEquals("0.001 UNKNOWN", readings.getText());
            editor.open(Files.writeString(root.resolve("broken.json"), "{"));
            waitForWorker(editor.page);
            assertEquals("0.001 UNKNOWN", readings.getText());
            assertTrue(status.getText().contains("Cannot open"));
            editor.save(target);
            waitForWorker(editor.page);
            assertTrue(status.getText().contains("already exists"));
        });
    }

    @Test void selectingAnIntervalEditsTheExactReading() throws Exception {
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#scenariosTab")).fire();
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var plot = (javafx.scene.canvas.Canvas) scene.lookup("#availabilityPlot");
            assertTrue(plot.getWidth() > 50);
            plot.getOnMouseClicked().handle(new javafx.scene.input.MouseEvent(
                    javafx.scene.input.MouseEvent.MOUSE_CLICKED, plot.getWidth() * .4, 30, 25, 30,
                    javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false,
                    false, false, false, false, false, true, null));
            var time = (TextField) scene.lookup("#segmentTime");
            var rows = (javafx.scene.control.TextArea) scene.lookup("#scenarioReadings");
            assertEquals("180", time.getText());
            time.setText("150.001");
            ((Button) scene.lookup("#segmentApply")).fire();
            assertTrue(rows.getText().contains("150.001 UNAVAILABLE"));
            var edited = rows.getText();
            ((Button) scene.lookup("#segmentAdd")).fire();
            assertEquals(edited, rows.getText());
            time.setText("270");
            ((Button) scene.lookup("#segmentAdd")).fire();
            assertTrue(rows.getText().contains("270 UNAVAILABLE"));
            ((Button) scene.lookup("#segmentRemove")).fire();
            assertEquals(edited, rows.getText());
            rows.setText("invalid");
            assertTrue(plot.isDisabled());
            assertEquals("", time.getText());
        });
    }

    @Test void libraryReopensInAnotherWindow() throws Exception {
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#scenariosTab")).fire();
            ((javafx.scene.control.TitledPane) scene.lookup("#scenarioLibrary")).setExpanded(true);
            waitForWorker(view.scenarios.page);
            ((TextField) scene.lookup("#scenarioName")).setText("Łódź 1");
            ((javafx.scene.control.TextArea) scene.lookup("#scenarioReadings")).setText("3 UNKNOWN");
            ((Button) scene.lookup("#libraryAdd")).fire();
            waitForWorker(view.scenarios.page);
        });
        show(Locale.forLanguageTag("pl"), view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#scenariosTab")).fire();
            ((javafx.scene.control.TitledPane) scene.lookup("#scenarioLibrary")).setExpanded(true);
            waitForWorker(view.scenarios.page);
            assertEquals("Łódź 1", ((ComboBox<?>) scene.lookup("#scenarioLibraryFiles")).getValue());
            ((Button) scene.lookup("#libraryLoad")).fire();
            waitForWorker(view.scenarios.page);
            assertEquals("3 UNKNOWN", ((javafx.scene.control.TextArea) scene.lookup("#scenarioReadings")).getText());
        });
    }

    @Test void simulationReportPreservesPublishedInputsAndExportsSeparately() throws Exception {
        var target = root.resolve("result.md");
        var saved = new java.util.concurrent.CompletableFuture<java.util.concurrent.Future<Void>>();
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#scenariosTab")).fire();
            ((Button) scene.lookup("#simulationPublish")).fire();
            waitForWorker(view.scenarios.page);
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var refresh = scene.lookup("#simulationRefresh");
            if (refresh.isDisabled()) waitForWorker(refresh);
            assertTrue(((ToggleButton) scene.lookup("#reportsTab")).isSelected());
            assertFalse(scene.lookup("#simulationExport").isDisabled());
            assertTrue(scene.lookup("#reportsExport").isDisabled());
            ((javafx.scene.control.TextArea) view.scenarios.page.lookup("#scenarioReadings")).clear();
            ((Button) refresh).fire();
            waitForWorker(refresh);
            var preview = ((javafx.scene.control.TextArea) scene.lookup("#simulationPreview")).getText();
            assertTrue(preview.contains("480") && preview.contains("120"));
            saved.complete(view.reports.simulations.actions.save(target));
        });
        saved.get().get(15, TimeUnit.SECONDS);
        assertTrue(Files.readString(target).contains("180–300 s"));
    }

    @Test void comparesLibraryAndSavedReportAndClearsStaleStatistics() throws Exception {
        var model = new Appearance(root);
        var library = new org.openbullet.scenarios.ScenarioLibrary(model.scenarios());
        var reports = new org.openbullet.scenarios.ScenarioLibrary(model.simulationReports());
        show(Locale.ENGLISH, view -> {
            var input = view.scenarios.validate();
            library.add("Audit", input);
            reports.add("Missing", new org.openbullet.simulation.ControlScenario(input.control(),
                    input.horizon(), input.allowedInterruption(), java.util.List.of()));
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#reportsTab")).fire();
            var panel = (javafx.scene.control.TitledPane) scene.lookup("#parallelPanel");
            panel.setExpanded(true);
            waitForWorker(panel);
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var first = (ComboBox<?>) scene.lookup("#parallel1");
            var second = (ComboBox<?>) scene.lookup("#parallel2");
            var compare = (Button) scene.lookup("#parallelCompare");
            var export = (Button) scene.lookup("#parallelExport");
            first.getSelectionModel().select(1);
            second.getSelectionModel().select(1);
            compare.fire();
            assertTrue(export.isDisabled());
            second.getSelectionModel().select(2);
            compare.fire();
            waitForWorker(panel);
            var status = (javafx.scene.control.Label) scene.lookup("#parallelStatus");
            assertTrue(status.getText().contains("120 s (20.00%)"));
            assertTrue(status.getText().contains("480 s (80.00%)"));
            assertFalse(export.isDisabled());
            second.getSelectionModel().selectFirst();
            assertTrue(status.getText().isEmpty());
            assertTrue(export.isDisabled());
        });
    }

    @Test void auditsLibraryAndClearsPreviousResultsOnEmptyRun() throws Exception {
        show(Locale.ENGLISH, view -> {
            var directory = new Appearance(root).scenarios();
            new org.openbullet.scenarios.ScenarioLibrary(directory).add("Demo", view.scenarios.validate());
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#reportsTab")).fire();
            ((javafx.scene.control.TitledPane) scene.lookup("#auditPanel")).setExpanded(true);
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var start = (Button) scene.lookup("#auditStart");
            var export = scene.lookup("#auditExport");
            var rows = (javafx.scene.control.ListView<?>) scene.lookup("#auditRows");
            start.fire();
            waitForWorker(start);
            assertTrue(rows.getItems().getFirst().toString().contains("Demo · Within limit"));
            assertFalse(export.isDisabled());
            Files.delete(directory.resolve("Demo.json"));
            start.fire();
            waitForWorker(start);
            assertTrue(rows.getItems().isEmpty());
            assertTrue(export.isDisabled());
        });
    }

    @Test void exportsOnlyQualityFindingsAndClearsPreviousResultsOnFailure() throws Exception {
        var input = Files.writeString(root.resolve("local-name.csv"), "city,year\nPrivate,2024\nPrivate,2024\nOther,");
        var target = root.resolve("summary.md");
        var saved = new java.util.concurrent.CompletableFuture<java.util.concurrent.Future<Void>>();
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            ((ToggleButton) scene.lookup("#reportsTab")).fire();
            var panel = (DataQualityView) scene.lookup("#qualityPanel");
            panel.setExpanded(true);
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var open = scene.lookup("#qualityOpen");
            var preview = (javafx.scene.control.TextArea) scene.lookup("#qualityPreview");
            panel.inspect(input);
            waitForWorker(open);
            assertTrue(preview.getText().contains("Duplicates 1"));
            assertTrue(preview.getText().contains("Empty fields 1"));
            saved.complete(panel.actions.save(target));
            panel.inspect(root.resolve("missing.txt"));
            waitForWorker(open);
            assertTrue(preview.getText().isEmpty());
            assertTrue(scene.lookup("#qualityExport").isDisabled());
        });
        saved.get().get(15, TimeUnit.SECONDS);
        var content = Files.readString(target);
        assertTrue(content.contains("First occurrence in record 1"));
        assertFalse(content.contains("Private") || content.contains("local-name"));
    }

    @Test void followsSplitEventsAndRecognizesExpectedFailures() throws Exception {
        var path = Files.writeString(root.resolve("run.jsonl"), """
                {"side":"observer","phase":"sandbox","isolated":true,"ipSockets":false}
                {"side":"core","phase":"create"}
                """ + "{\"side\":\"java\",");
        show(Locale.ENGLISH, view -> {
            var panel = view.diagnostics.monitor;
            panel.setExpanded(true);
            var contents = panel.getContent();
            var counts = (javafx.scene.control.Label) contents.lookup("#e2eCounts");
            var status = (javafx.scene.control.Label) contents.lookup("#e2eStatus");
            var stop = (Button) contents.lookup("#e2eStop");
            var loop = new Object();
            counts.textProperty().addListener((_, _, value) -> {
                if (value.contains("C# 1 · Java 0")) Platform.runLater(() -> Platform.exitNestedEventLoop(loop, null));
            });
            panel.follow(path);
            Platform.enterNestedEventLoop(loop);
            assertFalse(stop.isDisabled());
            Files.writeString(path, """
                    "phase":"edit"}
                    {"side":"observer","phase":"tamper-web","exit":1,"expected":1,"ms":80}
                    {"side":"observer","phase":"worker-cleanup","cleaned":true}
                    {"side":"observer","phase":"complete","cleaned":true}
                    """, java.nio.file.StandardOpenOption.APPEND);
            waitForMonitor(stop);
            assertEquals("C# 1 · Java 1 · Observer 4", counts.getText());
            assertEquals("Tests completed and sandbox removed", status.getText());
        });
    }

    private static void waitForMonitor(Button stop) {
        if (stop.isDisabled()) return;
        var loop = new Object();
        javafx.beans.value.ChangeListener<Boolean> listener = (_, _, disabled) -> {
            if (disabled) Platform.runLater(() -> Platform.exitNestedEventLoop(loop, null));
        };
        stop.disabledProperty().addListener(listener);
        Platform.enterNestedEventLoop(loop);
        stop.disabledProperty().removeListener(listener);
    }

    @Test void monitorRejectsBrokenLogsAndStopsOnLeave() throws Exception {
        show(Locale.ENGLISH, view -> {
            var monitor = view.diagnostics.monitor;
            var content = monitor.getContent();
            var status = (javafx.scene.control.Label) content.lookup("#e2eStatus");
            var stop = (Button) content.lookup("#e2eStop");
            var path = root.resolve("events.jsonl");
            monitor.follow(Files.writeString(path, "{broken}\n"));
            waitForMonitor(stop);
            assertTrue(status.getText().startsWith("Invalid"));
            monitor.follow(Files.writeString(path, "{\"side\":\"observer\",\"phase\":\"failed\"}\n"));
            waitForMonitor(stop);
            assertEquals("Test run failed", status.getText());
            monitor.follow(Files.writeString(path, ""));
            view.diagnostics.leave();
            assertTrue(stop.isDisabled());
            assertEquals("Monitoring stopped", status.getText());
        });
    }

    @Test void archivesFailedLaunchAndReopensLogWithoutRunner() throws Exception {
        show(Locale.ENGLISH, view -> {
            var messages = java.util.ResourceBundle.getBundle("desktop", Locale.getDefault());
            var archive = root.resolve("runs");
            var panel = new E2eMonitor(messages, archive, root.resolve("absent"));
            var start = (Button) panel.getContent().lookup("#e2eStart");
            start.fire();
            waitForWorker(start);
            assertFalse(panel.running());
            var runs = E2eRun.history(archive);
            assertEquals(1, runs.size());
            var dir = runs.getFirst();
            assertTrue(Files.readString(dir.resolve("report.md")).contains(messages.getString("e2eFailed")));
            assertTrue(Files.readString(dir.resolve("report.html")).contains(messages.getString("e2eFailed")));
            assertTrue(Files.size(dir.resolve("report.pdf")) > 100);
            var reopened = new E2eMonitor(messages, archive, null);
            reopened.setExpanded(true);
            var content = reopened.getContent();
            assertTrue(content.lookup("#e2eStart").isDisabled());
            var history = (ComboBox<?>) content.lookup("#e2eHistory");
            assertEquals(1, history.getItems().size());
            history.getSelectionModel().selectFirst();
            waitForMonitor((Button) content.lookup("#e2eStop"));
            assertEquals(messages.getString("e2eFailed"), ((javafx.scene.control.Label) content.lookup("#e2eStatus")).getText());
        });
    }

    @Test void cancelledRunRetainsMeasurementsWithoutLaunchingAgain() throws Exception {
        var run = new E2eRun(root.resolve("absent"));
        run.cancel();
        var events = new java.util.ArrayList<String>();
        var dir = run.execute(root.resolve("history"), events::add);
        assertEquals(1, events.size());
        assertTrue(events.getFirst().contains("cancelled"));
        assertEquals(events, Files.readAllLines(dir.resolve("events.jsonl")));
        var samples = java.util.List.of(new E2ePerformance.Sample("create", 15),
                new E2ePerformance.Sample("edit", 45));
        var charts = E2ePerformance.charts(java.util.ResourceBundle.getBundle("desktop", Locale.ENGLISH), samples);
        assertEquals(30, charts.getFirst().average());
        assertEquals(60, charts.getLast().maximum());
    }

    @Test void regressionNeedsBothRelativeAndAbsoluteIncrease() {
        assertFalse(E2eComparison.regression(100, 199, 100));
        assertFalse(E2eComparison.regression(1000, 1199, 100));
        assertTrue(E2eComparison.regression(1000, 1200, 100));
        assertFalse(E2eComparison.regression(-1, 2000, 500));
        var samples = java.util.List.of(new E2ePerformance.Sample("edit", 100, 0, 110, 1024),
                new E2ePerformance.Sample("edit", 100, 1, 90, 2048));
        assertEquals(200, E2eComparison.cpu(samples));
        assertEquals(2048, E2eComparison.peak(samples));
        assertFalse(E2eComparison.compatible(samples, samples.reversed()));
        assertEquals(-1, E2eComparison.cpu(java.util.List.of(new E2ePerformance.Sample("edit", 50))));
    }

    @Test void scheduledRunsSkipBusyTicksAndStopOnShutdown() throws Exception {
        show(Locale.ENGLISH, view -> {
            var busy = new java.util.concurrent.atomic.AtomicBoolean();
            var launches = new java.util.concurrent.atomic.AtomicInteger();
            var schedule = new E2eSchedule(java.util.ResourceBundle.getBundle("desktop"), busy::get,
                    launches::incrementAndGet, true);
            schedule.tick();
            assertEquals(0, launches.get());
            ((CheckBox) schedule.lookup("#e2eSchedule")).fire();
            assertTrue(schedule.lookup("#e2eInterval").isDisabled());
            busy.set(true);
            schedule.tick();
            assertEquals(0, launches.get());
            busy.set(false);
            schedule.tick();
            assertEquals(1, launches.get());
            schedule.shutdown();
            schedule.tick();
            assertEquals(1, launches.get());
        });
    }

    @Test void comparesHistorySkippingDamagedCancelledAndIncompatibleRuns() throws Exception {
        String log = """
                {"side":"observer","phase":"sandbox","isolated":true,"ipSockets":false}
                {"side":"core","phase":"create"}
                {"side":"java","phase":"edit"}
                {"side":"observer","phase":"edit","exit":0,"expected":0,"ms":500,"cpuMs":600,"peakKiB":50000}
                {"side":"observer","phase":"worker-cleanup","cleaned":true}
                {"side":"observer","phase":"complete","cleaned":true}
                """;
        var logs = java.util.List.of(log, "{bad}\n", log.replace("complete", "cancelled"),
                log.replace("edit", "other"), log.replace("\"ms\":500", "\"ms\":800")
                        .replace("600,", "1600,").replace("50000", "80000"));
        for (int i = 0; i < logs.size(); i++) {
            var dir = Files.createDirectory(root.resolve("20260101-12000" + i + "-000-1"));
            Files.writeString(dir.resolve("events.jsonl"), logs.get(i));
        }
        show(Locale.ENGLISH, view -> {
            var messages = java.util.ResourceBundle.getBundle("desktop", Locale.ROOT);
            var monitor = new E2eMonitor(messages, root.resolve("."), null);
            monitor.setExpanded(true);
            var content = monitor.getContent();
            ((ComboBox<?>) content.lookup("#e2eHistory")).getSelectionModel().selectFirst();
            waitForMonitor((Button) content.lookup("#e2eStop"));
            var result = ((javafx.scene.control.Label) content.lookup("#e2eComparison")).getText();
            assertTrue(result.contains("20260101-120000-000-1"), result);
            assertTrue(result.contains("Possible regression") && result.contains("#1 edit"), result);
            assertTrue(result.contains("CPU, RAM"), result);
        });
    }
}
