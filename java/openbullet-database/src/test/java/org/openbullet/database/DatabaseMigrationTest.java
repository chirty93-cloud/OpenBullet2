package org.openbullet.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.database.DatabaseMigration.Step;

class DatabaseMigrationTest {
    private static final String ADD_WRAP = "ALTER TABLE preferences ADD COLUMN wrap INTEGER NOT NULL DEFAULT 0";
    private static final String ADD_INDEX = "CREATE INDEX by_theme ON preferences(theme)";
    private static final String ADD_HISTORY = "INSERT INTO __EFMigrationsHistory VALUES ('002_Index')";

    @TempDir Path directory;
    private Path source;
    private Path output;
    private DatabaseSchema initial;
    private DatabaseSchema middle;
    private DatabaseSchema latest;
    private Step first;
    private Step second;

    private static void execute(Path file, String... commands) throws SQLException {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString());
             var sql = db.createStatement()) {
            for (var command : commands) sql.execute(command);
        }
    }

    @BeforeEach
    void prepare() throws Exception {
        source = directory.resolve("źródło.db");
        output = directory.resolve("new.db");
        execute(source, "CREATE TABLE preferences(theme TEXT PRIMARY KEY, detail BLOB, note TEXT)",
                "INSERT INTO preferences VALUES ('Łąka',X'00FF',NULL)",
                "CREATE TABLE __EFMigrationsHistory(MigrationId TEXT PRIMARY KEY)",
                "INSERT INTO __EFMigrationsHistory VALUES ('001_Create')");
        initial = DatabaseBackup.inspectSchema(source);
        var reference = Files.copy(source, directory.resolve("reference.db"));
        execute(reference, ADD_WRAP, "PRAGMA user_version=1");
        middle = DatabaseBackup.inspectSchema(reference);
        execute(reference, ADD_INDEX, ADD_HISTORY);
        latest = DatabaseBackup.inspectSchema(reference);
        Files.delete(reference);
        first = new Step(initial, middle, List.of(ADD_WRAP, "UPDATE preferences SET wrap=1"));
        second = new Step(middle, latest, List.of(ADD_INDEX, ADD_HISTORY));
    }

    @Test
    void migratesAndVerifiesWithoutChangingSource() throws Exception {
        var original = Files.readAllBytes(source);
        var plan = new DatabaseMigration(List.of(first, second));
        String digest = plan.migrate(source, output);
        DatabaseBackup.verify(output, digest);
        assertEquals(latest, DatabaseBackup.inspectSchema(output));
        assertArrayEquals(original, Files.readAllBytes(source));
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + output);
             var sql = db.createStatement();
             var rows = sql.executeQuery("SELECT * FROM preferences INDEXED BY by_theme")) {
            assertTrue(rows.next());
            assertEquals("Łąka", rows.getString("theme"));
            assertArrayEquals(new byte[]{0, -1}, rows.getBytes("detail"));
            assertNull(rows.getString("note"));
            assertEquals(1, rows.getInt("wrap"));
            assertFalse(rows.next());
        }
    }

    @Test
    void encryptedRestoreAndRollbackPreserveValuesAcrossMigration() throws Exception {
        execute(source, """
                INSERT INTO preferences(rowid, theme, detail, note) VALUES
                    (42, 'Noc 🌙', X'', ''),
                    (4294967297, 'Świt', NULL, 'Żółć' || char(10) || '東京')
                """);
        var original = Files.readAllBytes(source);
        var plan = new DatabaseMigration(List.of(first, second));
        DatabaseBackup.verify(output, plan.migrate(source, output));
        var password = "test-only-Łódź".toCharArray();
        var archive = directory.resolve("after.db.enc");
        DatabaseBackup.saveEncrypted(output, archive, password);
        DatabaseBackup.verifyEncrypted(archive, password);
        Files.delete(output);

        var destination = Files.copy(source, directory.resolve("destination.db"));
        var rollback = DatabaseBackup.restoreEncrypted(archive, password, destination, latest).orElseThrow();
        assertEquals(latest, DatabaseBackup.inspectSchema(destination));
        assertPreferences(destination, true);

        DatabaseBackup.verifyEncrypted(rollback, password);
        var recovered = directory.resolve("recovered.db");
        assertTrue(DatabaseBackup.restoreEncrypted(rollback, password, recovered, initial).isEmpty());
        assertEquals(initial, DatabaseBackup.inspectSchema(recovered));
        assertArrayEquals(original, Files.readAllBytes(recovered));
        assertPreferences(recovered, false);
        assertArrayEquals(original, Files.readAllBytes(source));
    }

    private static void assertPreferences(Path file, boolean migrated) throws SQLException {
        var url = "jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=ro&immutable=1";
        try (var db = DriverManager.getConnection(url);
             var sql = db.createStatement();
             var rows = sql.executeQuery("SELECT rowid, *, typeof(detail) AS storage FROM preferences ORDER BY rowid")) {
            assertTrue(rows.next());
            assertEquals(1L, rows.getLong("rowid"));
            assertEquals("Łąka", rows.getString("theme"));
            assertEquals("blob", rows.getString("storage"));
            assertArrayEquals(new byte[]{0, -1}, rows.getBytes("detail"));
            assertNull(rows.getString("note"));
            if (migrated) assertEquals(1, rows.getInt("wrap"));

            assertTrue(rows.next());
            assertEquals(42L, rows.getLong("rowid"));
            assertEquals("Noc 🌙", rows.getString("theme"));
            assertEquals("blob", rows.getString("storage"));
            assertArrayEquals(new byte[0], rows.getBytes("detail"));
            assertEquals("", rows.getString("note"));
            if (migrated) assertEquals(1, rows.getInt("wrap"));

            assertTrue(rows.next());
            assertEquals(4294967297L, rows.getLong("rowid"));
            assertEquals("Świt", rows.getString("theme"));
            assertEquals("null", rows.getString("storage"));
            assertNull(rows.getBytes("detail"));
            assertEquals("Żółć\n東京", rows.getString("note"));
            if (migrated) assertEquals(1, rows.getInt("wrap"));
            assertFalse(rows.next());
        }
    }

    @Test
    void preMigrationArchiveCannotReplaceMigratedDatabaseUnderLatestSchema() throws Exception {
        var password = "test-only-Łódź".toCharArray();
        var archive = directory.resolve("before.db.enc");
        DatabaseBackup.saveEncrypted(source, archive, password);
        var plan = new DatabaseMigration(List.of(first, second));
        var checksum = plan.migrate(source, output);
        assertThrows(SQLException.class, () -> DatabaseBackup.restoreEncrypted(archive, password, output, latest));
        DatabaseBackup.verify(output, checksum);
        try (var files = Files.list(directory)) {
            assertEquals(java.util.Set.of(source, archive, output), java.util.Set.copyOf(files.toList()));
        }
    }

    @Test
    void resumesAtIntermediateSchemaAndSkipsCompletedPlan() throws Exception {
        execute(source, ADD_WRAP, "PRAGMA user_version=1");
        var plan = new DatabaseMigration(List.of(first, second));
        plan.migrate(source, output);
        Path repeated = directory.resolve("repeated.db");
        plan.migrate(output, repeated);
        assertEquals(latest, DatabaseBackup.inspectSchema(repeated));
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + repeated);
             var sql = db.createStatement();
             var rows = sql.executeQuery("SELECT wrap FROM preferences")) {
            assertTrue(rows.next());
            assertEquals(0, rows.getInt(1));
        }
    }

    @Test
    void failedSecondStepDoesNotPublishPartialResults() throws Exception {
        var broken = new Step(middle, latest, List.of(ADD_INDEX, "INSERT INTO missing VALUES(1)"));
        assertRejected(new DatabaseMigration(List.of(first, broken)));
    }

    @Test
    void rejectsIncorrectIntermediateSchema() throws Exception {
        var incomplete = new Step(initial, middle, List.of("DELETE FROM preferences"));
        assertRejected(new DatabaseMigration(List.of(incomplete, second)));
    }

    @Test
    void rejectsMissingEfHistoryUpdate() throws Exception {
        var incomplete = new Step(middle, latest, List.of(ADD_INDEX));
        assertRejected(new DatabaseMigration(List.of(first, incomplete)));
    }

    @Test
    void refusesUnexpectedStartingSchema() throws Exception {
        execute(source, "CREATE TABLE other(id INTEGER)");
        assertRejected(new DatabaseMigration(List.of(first, second)));
    }

    private void assertRejected(DatabaseMigration plan) throws Exception {
        byte[] original = Files.readAllBytes(source);
        assertThrows(SQLException.class, () -> plan.migrate(source, output));
        assertArrayEquals(original, Files.readAllBytes(source));
        try (var files = Files.list(directory)) {
            assertEquals(List.of(source), files.toList());
        }
    }

    @Test
    void doesNotOverwriteAnExistingDestination() throws Exception {
        Files.writeString(output, "keep");
        var plan = new DatabaseMigration(List.of(first));
        assertThrows(FileAlreadyExistsException.class, () -> plan.migrate(source, output));
        assertEquals("keep", Files.readString(output));
    }

    @Test
    void rejectsAmbiguousOrRegressivePlans() {
        assertThrows(IllegalArgumentException.class, () -> new DatabaseMigration(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DatabaseMigration(List.of(first, first)));
        assertThrows(IllegalArgumentException.class, () -> new Step(middle, initial, List.of(ADD_WRAP)));
        assertThrows(IllegalArgumentException.class, () -> new Step(latest, middle, List.of(ADD_INDEX)));
        assertThrows(IllegalArgumentException.class, () -> new Step(initial, middle, List.of(" ")));
        var same = new Step(initial, initial, List.of("SELECT 1"));
        assertThrows(IllegalArgumentException.class, () -> new DatabaseMigration(List.of(same)));
    }

    @Test
    void freezesPlanBeforeExecution() throws Exception {
        var commands = new ArrayList<>(List.of(ADD_WRAP));
        var steps = new ArrayList<>(List.of(new Step(initial, middle, commands)));
        var plan = new DatabaseMigration(steps);
        commands.clear();
        steps.clear();
        plan.migrate(source, output);
        assertEquals(middle, DatabaseBackup.inspectSchema(output));
    }

    @Test
    void currentCoreRequiresAllFiveMigrations() {
        assertThrows(IllegalArgumentException.class, () -> DatabaseMigration.forCurrentCore(initial));
    }

    @Test
    void currentCoreChecksDefinitionsAndPreservesHistory() throws Exception {
        execute(source, "DELETE FROM __EFMigrationsHistory", """
                INSERT INTO __EFMigrationsHistory VALUES
                  ('20201228145119_Initial'),
                  ('20240220175839_ProxyGroupDeleteRelationships'),
                  ('20260517130000_AddProxyQuality'),
                  ('20260525061437_AddJobLastRunOutcome'),
                  ('20260525135155_ChangeWordlistTotalToLong')
                """);
        var reference = DatabaseBackup.inspectSchema(source);
        var plan = DatabaseMigration.forCurrentCore(reference);
        var checksum = plan.migrate(source, output);
        DatabaseBackup.verify(output, checksum);
        assertEquals(reference, DatabaseBackup.inspectSchema(output));

        Files.delete(output);
        execute(source, "CREATE INDEX unexpected ON preferences(theme)");
        assertRejected(plan);
    }
}
