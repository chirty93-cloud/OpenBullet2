package org.openbullet.migration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openbullet.database.DatabaseBackup;
import org.openbullet.settings.SettingsBackup;
import org.openbullet.settings.ThemeBackup;
import org.openbullet.settings.ThemeStore.Selection;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MigrationRehearsalTest {
    @TempDir Path root;
    Path settings, database, reference, work, existing;

    @BeforeEach void prepare() throws Exception {
        work = Files.createDirectory(root.resolve("próba #1"));
        existing = Files.writeString(work.resolve("first.json"), "keep");
        settings = Files.writeString(root.resolve("settings.json"),
                """
                {"GeneralSettings":{},"private":"Łódź"}
                """);
        database = root.resolve("source.db");
        reference = root.resolve("reference.db");
        execute(reference,
                "CREATE TABLE __EFMigrationsHistory(MigrationId TEXT PRIMARY KEY)",
                """
                INSERT INTO __EFMigrationsHistory VALUES
                  ('20201228145119_Initial'),
                  ('20240220175839_ProxyGroupDeleteRelationships'),
                  ('20260517130000_AddProxyQuality'),
                  ('20260525061437_AddJobLastRunOutcome'),
                  ('20260525135155_ChangeWordlistTotalToLong')
                """,
                "CREATE TABLE \"zażółć\"\"test\" (id INTEGER PRIMARY KEY AUTOINCREMENT, note TEXT)",
                "CREATE TABLE empty_table(id INTEGER)");
        Files.copy(reference, database);
        execute(database, "INSERT INTO \"zażółć\"\"test\"(note) VALUES ('Łódź'), (NULL)");
    }

    private static void execute(Path file, String... commands) throws SQLException {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString());
             var sql = db.createStatement()) {
            for (String command : commands) sql.execute(command);
        }
    }

    @AfterEach void onlyOriginalFileRemains() throws IOException {
        try (var files = Files.list(work)) {
            assertEquals(List.of(existing), files.toList());
        }
        assertEquals("keep", Files.readString(existing));
    }

    private MigrationRehearsal.Report rehearse() throws Exception {
        return MigrationRehearsal.run(settings, database, reference, work);
    }

    private MigrationRehearsal.ThemeReport withThemes(Path themes) throws Exception {
        return MigrationRehearsal.runWithThemes(settings, database, reference, themes, work);
    }

    @Nested
    class Encrypted {
        private final char[] jsonKey = "test-settings-Łódź".toCharArray();
        private final char[] dbKey = "test-db".toCharArray();
        private final char[] cssKey = "test-css".toCharArray();
        private MigrationRehearsal.EncryptedBackups backups;
        private Path live;

        @BeforeEach void archive() throws Exception {
            live = Files.writeString(root.resolve("OpenBulletSettings.json"), """
                    {"CustomizationSettings":{"Theme":"Łąka"},"GeneralSettings":{"Culture":"pl"}}
                    """);
            var themes = Files.createDirectory(root.resolve("Themes"));
            Files.writeString(themes.resolve("Łąka.css"), "body {}");
            Files.createFile(themes.resolve("Noc.css"));
            backups = new MigrationRehearsal.EncryptedBackups(root.resolve("OpenBulletSettings.json.enc"),
                    root.resolve("database.enc"), root.resolve("themes.obt"));
            new SettingsBackup(root).save(jsonKey);
            DatabaseBackup.saveEncrypted(database, backups.database(), dbKey);
            ThemeBackup.save(themes, backups.themes(), cssKey);
        }

        private MigrationRehearsal.ThemeReport run() throws Exception {
            return MigrationRehearsal.runEncrypted(backups, reference, work, jsonKey, dbKey, cssKey);
        }

        @Test void usesOnlyArchivesAndLeavesLaterEditsAlone() throws Exception {
            var expected = MigrationRehearsal.runWithThemes(live, database, reference, root.resolve("Themes"), work);
            Files.writeString(live, "later change");
            Files.delete(root.resolve("Themes/Łąka.css"));
            Files.delete(database);
            var original = Files.readAllBytes(backups.settings());
            var db = Files.readAllBytes(backups.database());
            var css = Files.readAllBytes(backups.themes());
            var result = run();
            assertEquals(expected, result);
            assertEquals(Selection.PRESENT, result.selection());
            assertEquals(2, result.themeCount());
            assertEquals("later change", Files.readString(live));
            assertFalse(Files.exists(database));
            assertFalse(Files.exists(root.resolve("Themes/Łąka.css")));
            assertArrayEquals(original, Files.readAllBytes(backups.settings()));
            assertArrayEquals(db, Files.readAllBytes(backups.database()));
            assertArrayEquals(css, Files.readAllBytes(backups.themes()));
        }

        @Test void rejectsWrongSettingsPassword() {
            jsonKey[0] = 'X';
            assertThrows(GeneralSecurityException.class, this::run);
        }

        @Test void cleansUpSettingsAfterDatabaseAuthenticationFailure() {
            dbKey[0] = 'X';
            assertThrows(IOException.class, this::run);
        }

        @Test void cleansUpDatabaseAndSettingsAfterThemeTampering() throws IOException {
            var bytes = Files.readAllBytes(backups.themes());
            bytes[bytes.length - 1] ^= 1;
            Files.write(backups.themes(), bytes);
            assertThrows(GeneralSecurityException.class, this::run);
            assertArrayEquals(bytes, Files.readAllBytes(backups.themes()));
        }

        @Test void requiresIndependentMatchingSchema() throws Exception {
            execute(reference, "CREATE INDEX unexpected ON empty_table(id)");
            assertThrows(SQLException.class, this::run);
        }

        @Test void cleansUpAllRestoredFilesAfterInvalidSettings() throws Exception {
            Files.writeString(live, "{\"GeneralSettings\":{\"Culture\":42}}");
            new SettingsBackup(root).save(jsonKey);
            assertThrows(IllegalArgumentException.class, this::run);
        }
    }

    @ParameterizedTest
    @CsvSource({"Łąka,PRESENT", "łąka,CASE_MISMATCH", "Other,MISSING", "'',UNSET"})
    void checksPortableSelectionWithoutDisclosingNames(String name, Selection expected) throws Exception {
        var themes = Files.createDirectory(root.resolve("Themes"));
        var css = Files.write(themes.resolve("Łąka.css"), new byte[]{0, -1, 42});
        Files.createFile(themes.resolve("Noc.2.css"));
        Files.writeString(themes.resolve("other.txt"), "keep");
        Files.writeString(settings, """
                {"CustomizationSettings":{"Theme":"%s"}}
                """.formatted(name));
        var json = Files.readAllBytes(settings);
        var report = withThemes(themes);
        assertEquals(rehearse(), report.database());
        assertEquals(2, report.themeCount());
        assertEquals(expected, report.selection());
        assertFalse(report.toString().contains("Łąka"));
        assertArrayEquals(json, Files.readAllBytes(settings));
        assertArrayEquals(new byte[]{0, -1, 42}, Files.readAllBytes(css));
        assertEquals("keep", Files.readString(themes.resolve("other.txt")));
    }

    @Test void distinguishesMissingDirectoryFromEmptyAndEmptyStylesheet() throws Exception {
        var themes = root.resolve("Themes");
        assertThrows(IOException.class, () -> withThemes(themes));
        assertFalse(Files.exists(themes));
        Files.createDirectory(themes);
        var empty = withThemes(themes);
        assertEquals(0, empty.themeCount());
        assertEquals(Selection.MISSING, empty.selection());
        Files.createFile(themes.resolve("Default.css"));
        assertEquals(Selection.PRESENT, withThemes(themes).selection());
    }

    @Test void cleansUpCopiedThemesWhenDatabaseFails() throws Exception {
        var themes = Files.createDirectory(root.resolve("Themes"));
        var css = Files.writeString(themes.resolve("Default.css"), "body {}");
        execute(database, "CREATE INDEX unexpected ON empty_table(id)");
        assertThrows(SQLException.class, () -> withThemes(themes));
        assertEquals("body {}", Files.readString(css));
    }

    @Test void rejectsUnsafeSelectionOnlyWhenCheckingThemes() throws Exception {
        var themes = Files.createDirectory(root.resolve("Themes"));
        Files.writeString(settings, """
                {"CustomizationSettings":{"Theme":"../outside"}}
                """);
        assertThrows(IllegalArgumentException.class, () -> withThemes(themes));
        assertEquals(3, rehearse().tableCount());
    }

    @Test void repeatableAndLeavesAllInputsUnchanged() throws Exception {
        var original = Files.readAllBytes(database);
        var baseline = Files.readAllBytes(reference);
        var json = Files.readAllBytes(settings);
        var report = rehearse();
        assertEquals(3, report.tableCount());
        assertEquals(7L, report.rowCount());
        assertEquals(report, rehearse());
        assertArrayEquals(original, Files.readAllBytes(database));
        assertArrayEquals(baseline, Files.readAllBytes(reference));
        assertArrayEquals(json, Files.readAllBytes(settings));
    }

    @Test void cleansUpSettingsAfterSchemaMismatch() throws Exception {
        execute(database, "CREATE INDEX unexpected ON empty_table(id)");
        assertThrows(SQLException.class, this::rehearse);
    }

    @Test void refusesIncompleteHistory() throws Exception {
        execute(reference, "DELETE FROM __EFMigrationsHistory");
        assertThrows(IllegalArgumentException.class, this::rehearse);
    }

    @Test void rejectsSourceAsItsOwnReference() {
        reference = database;
        assertThrows(IOException.class, this::rehearse);
    }

    @Test void rejectsInvalidSettings() throws Exception {
        Files.writeString(settings, "{\"GeneralSettings\":false}");
        assertThrows(IllegalArgumentException.class, this::rehearse);
    }

    @Test void rejectsMalformedUtf8() throws Exception {
        Files.write(settings, new byte[]{(byte) 0xff});
        assertThrows(IOException.class, this::rehearse);
    }

    @Test void leavesSidecarUntouched() throws Exception {
        var sidecar = Files.writeString(root.resolve("source.db-wal"), "keep");
        assertThrows(IOException.class, this::rehearse);
        assertEquals("keep", Files.readString(sidecar));
    }
}
