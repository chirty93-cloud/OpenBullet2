package org.openbullet.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openbullet.database.AdministrativeService;
import org.openbullet.database.CoreIntegrityRepository;
import org.openbullet.database.GuestSummaryRepository;
import org.openbullet.database.DatabaseBackup;
import org.openbullet.database.DatabaseMigration;
import org.openbullet.database.DbGuestRepository;
import org.openbullet.database.GuestEntity;
import org.openbullet.database.SqliteDatabase;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "EMPTY_CORE_FIXTURES", matches = ".+")
class EmptyCoreTest {
    private final Path fixtures = Path.of(System.getenv("EMPTY_CORE_FIXTURES"));

    @ParameterizedTest
    @ValueSource(strings = {"reference.db", "resumed-1.db", "resumed-2.db", "resumed-3.db", "resumed-4.db"})
    void validatesEntityKeysWithoutModifyingMigratedFiles(String fixture, @TempDir Path root) throws Exception {
        var source = fixtures.resolve(fixture);
        var copy = Files.copy(source, root.resolve("audit.db"));
        var schema = DatabaseBackup.inspectSchema(fixtures.resolve("reference.db"));
        var audit = new CoreIntegrityRepository(new SqliteDatabase(copy));
        var report = audit.inspect(schema);
        assertTrue(report.valid());
        assertEquals(7, report.tablesChecked());
        var snapshot = new AdministrativeService(new SqliteDatabase(copy), schema).load();
        assertEquals(report, snapshot.integrity());
        assertTrue(snapshot.guests().isEmpty());
        assertEquals(-1, Files.mismatch(source, copy));
    }

    @Test void reportsInvalidKeysAndRejectsChangedSchema(@TempDir Path root) throws Exception {
        var source = fixtures.resolve("reference.db");
        var copy = Files.copy(source, root.resolve("invalid.db"));
        var audit = new CoreIntegrityRepository(new SqliteDatabase(copy));
        var expected = DatabaseBackup.inspectSchema(source);
        String url = "jdbc:sqlite:" + copy.toUri().toASCIIString() + "?mode=rw";
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
            sql.execute("CREATE TABLE audit_test(guest INTEGER REFERENCES Guests(Id))");
        }
        assertThrows(SQLException.class, () -> audit.inspect(expected));
        var extended = DatabaseBackup.inspectSchema(copy);
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
            sql.execute("PRAGMA foreign_keys=OFF");
            sql.execute("INSERT INTO audit_test VALUES (999)");
            sql.execute("""
                    INSERT INTO Guests(Id, AccessExpiration) VALUES
                    (-2147483649, '2024-01-01 00:00:00'), (2147483648, '2024-01-01 00:00:00'),
                    (-2147483648, '2024-01-01 00:00:00'), (2147483647, '2024-01-01 00:00:00')
                    """);
        }
        var report = audit.inspect(extended);
        assertFalse(report.valid());
        assertEquals(2, report.invalidIds());
        assertEquals(1, report.foreignKeyViolations());
    }

    @Test void guestRepositoryMatchesMigratedCoreTable(@TempDir Path root) throws Exception {
        var copy = Files.copy(fixtures.resolve("reference.db"), root.resolve("guests.db"));
        var guests = new DbGuestRepository(new SqliteDatabase(copy));
        assertTrue(guests.getAll().isEmpty());
        var guest = new GuestEntity();
        guest.setUsername("Test Łódź");
        guest.setAccessExpiration(LocalDateTime.of(2024, 2, 29, 0, 0, 0, 100));
        guests.add(guest);
        assertTrue(guest.getId() > 0);
        assertEquals(guest.summary(), guests.get(guest.getId()).orElseThrow().summary());
        var summaries = new GuestSummaryRepository(new SqliteDatabase(copy));
        assertEquals(List.of(guest.summary()), summaries.getAll());
        var expected = DatabaseBackup.inspectSchema(fixtures.resolve("reference.db"));
        var admin = new AdministrativeService(new SqliteDatabase(copy), expected);
        assertEquals(guest.summary(), admin.load().guest(guest.getId()).orElseThrow());
        guest.setUsername(null);
        guests.update(guest);
        assertNull(guests.get(guest.getId()).orElseThrow().getUsername());
        guests.delete(guest);
        assertTrue(guests.getAll().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"reference.db", "resumed-1.db", "resumed-2.db", "resumed-3.db", "resumed-4.db"})
    void guestDeletionPreservesDependentRowsAcrossUpgrades(String fixture, @TempDir Path root) throws Exception {
        var copy = Files.copy(fixtures.resolve(fixture), root.resolve("guest-integrity.db"));
        var database = new SqliteDatabase(copy);
        var guests = new DbGuestRepository(database);
        var removed = new GuestEntity();
        var retained = new GuestEntity();
        guests.addAll(List.of(removed, retained));

        // Empty synthetic rows only. Exercise the FK action in the actual migrated schema.
        database.transaction(db -> {
            try (var sql = db.prepareStatement("""
                    INSERT INTO ProxyGroups (OwnerId) VALUES (?), (?), (?), (NULL)
                    """)) {
                sql.setInt(1, removed.getId());
                sql.setInt(2, removed.getId());
                sql.setInt(3, retained.getId());
                assertEquals(4, sql.executeUpdate());
            }
            return null;
        });

        // A later failure must undo both the delete and SQLite's SET NULL action.
        var missing = new GuestEntity();
        missing.setId(Integer.MAX_VALUE);
        var error = assertThrows(SQLException.class, () -> guests.deleteAll(List.of(removed, missing)));
        assertEquals("02000", error.getSQLState());
        assertTrue(guests.get(removed.getId()).isPresent());
        assertGuestReferences(database, removed.getId(), retained.getId());

        guests.delete(removed);
        assertTrue(guests.get(removed.getId()).isEmpty());
        assertTrue(guests.get(retained.getId()).isPresent());
        assertGuestReferences(database, null, retained.getId());
    }

    private static void assertGuestReferences(SqliteDatabase database, Integer firstOwner, int secondOwner)
            throws SQLException {
        database.read(db -> {
            try (var sql = db.createStatement()) {
                try (var rows = sql.executeQuery("SELECT OwnerId FROM ProxyGroups ORDER BY Id")) {
                    for (Integer expected : new Integer[]{firstOwner, firstOwner, secondOwner, null}) {
                        assertTrue(rows.next());
                        assertEquals(expected, rows.getObject(1));
                    }
                    assertFalse(rows.next());
                }
                try (var violations = sql.executeQuery("PRAGMA foreign_key_check")) {
                    assertFalse(violations.next());
                }
            }
            return null;
        });
    }

    @Test void coreEntityKeysAreRequiredSqliteIntegers() throws SQLException {
        var url = "jdbc:sqlite:" + fixtures.resolve("reference.db").toUri().toASCIIString() + "?mode=ro&immutable=1";
        try (var db = DriverManager.getConnection(url);
             var sql = db.createStatement();
             var keys = sql.executeQuery("""
                     SELECT col.type, col."notnull", col.pk
                     FROM sqlite_schema AS tbl, pragma_table_info(tbl.name) AS col
                     WHERE tbl.type = 'table' AND tbl.name NOT GLOB '__EF*' AND col.name = 'Id'
                     """)) {
            int count = 0;
            while (keys.next()) {
                assertEquals("INTEGER", keys.getString(1));
                assertEquals(1, keys.getInt(2));
                assertEquals(1, keys.getInt(3));
                count++;
            }
            assertEquals(7, count);
        }
    }

    @Test void rehearsesTwoIndependentEfCoreDatabases(@TempDir Path root) throws Exception {
        checkCurrent(root, fixtures.resolve("source.db"));
    }

    @Test void preservesHistoricalEfVersions(@TempDir Path root) throws Exception {
        var historical = fixtures.resolve("history.db");
        checkCurrent(root, historical);
        var schema = DatabaseBackup.inspectSchema(root.resolve("baseline.db"));
        var output = root.resolve("transferred.db");
        var digest = DatabaseMigration.forCurrentCore(schema).migrate(root.resolve("input.db"), output);
        DatabaseBackup.verify(output, digest);
        assertEquals(schema, DatabaseBackup.inspectSchema(output));

        var expected = List.of("5.0.8", "6.0.6", "8.0.6", "10.0.7", "10.0.7");
        for (var file : List.of(historical, output)) {
            var url = "jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=ro&immutable=1";
            try (var db = DriverManager.getConnection(url);
                 var sql = db.createStatement();
                 var rows = sql.executeQuery("""
                         SELECT MigrationId, ProductVersion FROM __EFMigrationsHistory ORDER BY MigrationId
                         """)) {
                for (int i = 0; i < expected.size(); i++) {
                    assertTrue(rows.next());
                    assertEquals(schema.migrations().get(i), rows.getString(1));
                    assertEquals(expected.get(i), rows.getString(2));
                }
                assertFalse(rows.next());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4})
    void requiresCompletedUpgrade(int stage, @TempDir Path root) throws Exception {
        var reference = fixtures.resolve("reference.db");
        var intermediate = fixtures.resolve("stage-" + stage + ".db");
        var current = DatabaseBackup.inspectSchema(reference);
        assertEquals(current.migrations().subList(0, stage),
                DatabaseBackup.inspectSchema(intermediate).migrations());

        var input = Files.copy(intermediate, root.resolve("old.db"));
        var baseline = Files.copy(reference, root.resolve("reference.db"));
        var settings = Files.writeString(root.resolve("old.json"), "{\"GeneralSettings\":{}}");
        var work = Files.createDirectory(root.resolve("old-work"));
        assertThrows(SQLException.class, () -> MigrationRehearsal.run(settings, input, baseline, work));
        assertEquals(-1L, Files.mismatch(intermediate, input));
        assertEquals(-1L, Files.mismatch(reference, baseline));
        assertEmpty(work);

        checkCurrent(root, fixtures.resolve("resumed-" + stage + ".db"));
    }

    private void checkCurrent(Path root, Path source) throws Exception {
        var reference = fixtures.resolve("reference.db");
        var schema = DatabaseBackup.inspectSchema(reference);
        assertEquals(5, schema.migrations().size());
        assertEquals(schema, DatabaseBackup.inspectSchema(source));

        var input = Files.copy(source, root.resolve("input.db"));
        var baseline = Files.copy(reference, root.resolve("baseline.db"));
        var settings = Files.writeString(root.resolve("settings.json"), "{\"GeneralSettings\":{}}");
        var work = Files.createDirectory(root.resolve("work"));
        var report = MigrationRehearsal.run(settings, input, baseline, work);

        assertEquals(9, report.tableCount());
        assertEquals(5, report.rowCount());
        assertEquals(-1L, Files.mismatch(source, input));
        assertEquals(-1L, Files.mismatch(reference, baseline));
        assertEmpty(work);
    }

    private static void assertEmpty(Path work) throws java.io.IOException {
        try (var files = Files.list(work)) {
            assertEquals(List.of(), files.toList());
        }
    }
}
