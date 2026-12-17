package org.openbullet.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseSchemaTest {
    @TempDir Path directory;
    private Path live;
    private Path archive;
    private DatabaseSchema baseline;

    private void execute(String... statements) throws SQLException {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + live);
             var sql = db.createStatement()) {
            for (String statement : statements) sql.execute(statement);
        }
    }

    @BeforeEach
    void prepare() throws Exception {
        live = directory.resolve("reference.db");
        archive = directory.resolve("snapshot");
        execute("PRAGMA application_id=1234", "PRAGMA user_version=7",
                "CREATE TABLE notes(id INTEGER PRIMARY KEY, title TEXT)",
                "CREATE TABLE __EFMigrationsHistory(MigrationId TEXT PRIMARY KEY, ProductVersion TEXT)",
                "INSERT INTO __EFMigrationsHistory VALUES ('002_B', '10'), ('001_A', '10')");
        baseline = DatabaseBackup.inspectSchema(live);
    }

    @Test
    void matchesReferenceComputedWithPythonSqliteAndHashlib() {
        var expected = new DatabaseSchema(1234, 7,
                "5ced69660bf24e2cf8415e2d692bd6cd10c81034b8ff2b48f605f2be1a510a09",
                List.of("001_A", "002_B"));
        assertEquals(expected, baseline);
    }

    @Test
    void rejectsMalformedMigrationHistory() throws Exception {
        execute("INSERT INTO __EFMigrationsHistory VALUES ('', '10')");
        assertThrows(SQLException.class, () -> DatabaseBackup.inspectSchema(live));
    }

    @Test
    void baselineIgnoresRowsAndInternalStatistics() throws Exception {
        assertEquals(1234, baseline.applicationId());
        assertEquals(7, baseline.userVersion());
        assertEquals(64, baseline.ddlSha256().length());
        assertEquals(List.of("001_A", "002_B"), baseline.migrations());
        assertThrows(UnsupportedOperationException.class, () -> baseline.migrations().clear());
        execute("INSERT INTO notes VALUES(1, 'Łódź')", "ANALYZE", "VACUUM");
        var after = DatabaseBackup.inspectSchema(live);
        assertEquals(baseline, after);
        String digest = DatabaseBackup.save(live, archive);
        Files.writeString(live, "damaged");
        assertTrue(DatabaseBackup.restore(archive, digest, live, baseline).isPresent());
        assertEquals(baseline, DatabaseBackup.inspectSchema(live));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "PRAGMA application_id=888",
            "PRAGMA user_version=8",
            "DELETE FROM __EFMigrationsHistory WHERE MigrationId='001_A'",
            "ALTER TABLE notes ADD COLUMN tag TEXT",
            "CREATE INDEX by_title ON notes(title)",
            "CREATE VIEW titles AS SELECT title FROM notes",
            "CREATE TRIGGER stamp AFTER DELETE ON notes BEGIN SELECT 1; END"
    })
    void refusesIncompatibleBackupBeforeRollbackOrReplacement(String change) throws Exception {
        String digest = DatabaseBackup.save(live, archive);
        execute(change);
        var required = DatabaseBackup.inspectSchema(live);
        var current = Files.readAllBytes(live);
        assertThrows(SQLException.class, () -> DatabaseBackup.restore(archive, digest, live, required));
        assertArrayEquals(current, Files.readAllBytes(live));
        try (var files = Files.list(directory)) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void checksEncryptedBackupBeforeCreatingDestination() throws Exception {
        char[] password = "test-only".toCharArray();
        DatabaseBackup.saveEncrypted(live, archive, password);
        execute("DROP TABLE __EFMigrationsHistory");
        var other = DatabaseBackup.inspectSchema(live);
        assertTrue(other.migrations().isEmpty());
        Files.delete(live);
        assertThrows(SQLException.class, () -> DatabaseBackup.restoreEncrypted(archive, password, live, other));
        assertFalse(Files.exists(live));
        assertTrue(DatabaseBackup.restoreEncrypted(archive, password, live, baseline).isEmpty());
        assertEquals(baseline, DatabaseBackup.inspectSchema(live));
    }
}
