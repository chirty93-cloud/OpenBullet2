package org.openbullet.migration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
