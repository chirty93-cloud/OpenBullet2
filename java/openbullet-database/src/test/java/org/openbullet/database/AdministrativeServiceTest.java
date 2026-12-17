package org.openbullet.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLDataException;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdministrativeServiceTest {
    @TempDir Path directory;
    private Path file;
    private SqliteDatabase database;
    private DatabaseSchema expected;
    private AdministrativeService service;

    @BeforeEach void setup() throws Exception {
        file = Files.createFile(directory.resolve("admin.db"));
        database = new SqliteDatabase(file);
        database.transaction(db -> {
            try (var sql = db.createStatement()) {
                // No private columns are available to the guest projection.
                sql.execute("CREATE TABLE Guests(Id INTEGER PRIMARY KEY, Username TEXT, AccessExpiration TEXT)");
                for (String name : List.of("Hits", "Jobs", "Proxies", "ProxyGroups", "Records", "Wordlists")) {
                    sql.execute("CREATE TABLE " + name + "(Id INTEGER PRIMARY KEY)");
                }
                sql.execute("CREATE TABLE links(guest INTEGER REFERENCES Guests(Id))");
            }
            return null;
        });
        var reference = Files.copy(file, directory.resolve("reference.db"));
        expected = DatabaseBackup.inspectSchema(reference);
        service = new AdministrativeService(database, expected);
    }

    private void execute(String statement) throws SQLException {
        database.transaction(db -> {
            try (var sql = db.createStatement()) {
                return sql.execute(statement);
            }
        });
    }

    @Test void returnsDetachedOrderedSummariesWithoutChangingTheFile() throws Exception {
        var empty = service.load();
        assertTrue(empty.integrity().valid());
        assertTrue(empty.guests().isEmpty());
        execute("""
                INSERT INTO Guests VALUES(5, 'private-name', '2025-01-02 03:04:05.0000001'),
                                         (2, NULL, '0001-01-01 00:00:00')
                """);
        var before = Files.readAllBytes(file);
        var snapshot = service.load();
        assertEquals(7, snapshot.integrity().tablesChecked());
        assertEquals(List.of(2, 5), snapshot.guests().stream().map(GuestEntity.Summary::id).toList());
        assertNull(snapshot.guest(2).orElseThrow().username());
        assertEquals(100, snapshot.guest(5).orElseThrow().accessExpiration().getNano());
        assertTrue(snapshot.guest(6).isEmpty());
        assertFalse(snapshot.toString().contains("private-name"));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.guests().clear());
        assertArrayEquals(before, Files.readAllBytes(file));
        assertTrue(empty.guests().isEmpty());
    }

    @Test void invalidIdSuppressesGuestQueryEvenWhenDateIsMalformed() throws SQLException {
        execute("INSERT INTO Guests VALUES(2147483648, 'private-name', 'invalid')");
        var snapshot = service.load();
        assertEquals(1, snapshot.integrity().invalidIds());
        assertTrue(snapshot.guests().isEmpty());
        assertTrue(snapshot.guest(1).isEmpty());
    }

    @Test void orphanedReferenceWithholdsOtherwiseValidRows() throws SQLException {
        execute("INSERT INTO Guests VALUES(1, 'private-name', '2024-01-01 00:00:00')");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString());
             var sql = db.createStatement()) {
            sql.execute("PRAGMA foreign_keys=OFF");
            sql.execute("INSERT INTO links VALUES(9)");
        }
        var snapshot = service.load();
        assertEquals(1, snapshot.integrity().foreignKeyViolations());
        assertTrue(snapshot.guests().isEmpty());
        execute("DELETE FROM links");
        assertTrue(service.load().guest(1).isPresent());
    }

    @Test void schemaChangeIsRejectedBeforeReadingGuests() throws SQLException {
        execute("ALTER TABLE Guests ADD COLUMN extra TEXT");
        assertThrows(SQLException.class, service::load);
    }

    @Test void invalidDateAbortsReadAndReleasesConnection() throws SQLException {
        execute("INSERT INTO Guests VALUES(1,NULL,'2024-01-01 00:00:00'),(2,NULL,'invalid')");
        assertThrows(SQLDataException.class, service::load);
        execute("DELETE FROM Guests WHERE Id=2");
        assertEquals(1, service.load().guests().size());
    }

    @Test void walCommitBetweenChecksAndProjectionIsVisibleOnlyOnNextRead() throws SQLException {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString());
             var sql = db.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
        }
        database.readSnapshot(reader -> {
            assertTrue(CoreIntegrityRepository.inspect(reader, expected).valid());
            execute("INSERT INTO Guests VALUES(1,NULL,'2024-01-01 00:00:00')");
            assertTrue(GuestSummaryRepository.getAll(reader).isEmpty());
            return null;
        });
        assertTrue(service.load().guest(1).isPresent());
    }
}
