package org.openbullet.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLDataException;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DbGuestRepositoryTest {
    @TempDir Path directory;
    private SqliteDatabase database;
    private IGuestRepository guests;

    @BeforeEach void setup() throws Exception {
        database = new SqliteDatabase(Files.createFile(directory.resolve("accounts.db")));
        database.transaction(db -> {
            try (var sql = db.createStatement()) {
                sql.execute("""
                        CREATE TABLE Guests(Id INTEGER PRIMARY KEY AUTOINCREMENT, Username TEXT,
                          PasswordHash TEXT, AccessExpiration TEXT NOT NULL, AllowedAddresses TEXT)
                        """);
            }
            return null;
        });
        guests = new DbGuestRepository(database);
    }

    private void seed(String expiration) throws SQLException {
        database.transaction(db -> {
            try (var sql = db.prepareStatement("""
                    INSERT INTO Guests VALUES(7, 'Łódź', 'opaque-a', ?, 'opaque-b')
                    """)) {
                sql.setString(1, expiration);
                return sql.executeUpdate();
            }
        });
    }

    @Test void defaultsAndNullsMatchCore() throws SQLException {
        var guest = new GuestEntity();
        assertThrows(NullPointerException.class, () -> guest.setAccessExpiration(null));
        guests.add(guest);
        var saved = guests.get(guest.getId()).orElseThrow();
        assertEquals(1, saved.getId());
        assertNull(saved.getUsername());
        assertNull(saved.passwordHash());
        assertNull(saved.allowedAddresses());
        assertEquals(LocalDateTime.of(1, 1, 1, 0, 0), saved.getAccessExpiration());
    }

    @Test void readsExistingRowAndProjectsOnlyAdministrativeFields() throws SQLException {
        seed("2024-02-29 12:34:56.0000001");
        var guest = guests.get(7).orElseThrow();
        assertEquals("opaque-a", guest.passwordHash());
        assertEquals("opaque-b", guest.allowedAddresses());
        assertEquals(new GuestEntity.Summary(7, "Łódź", LocalDateTime.of(2024, 2, 29, 12, 34, 56, 100)),
                guest.summary());
        assertFalse(guest.toString().contains("opaque"));
        assertFalse(guest.summary().toString().contains("opaque"));
    }

    @Test void detachedUpdateCannotClearUnmappedPrivateValues() throws SQLException {
        seed("2024-01-01 00:00:00");
        var detached = new GuestEntity();
        detached.setId(7);
        detached.setUsername("Żółć ' ?");
        detached.setAccessExpiration(LocalDateTime.of(2030, 1, 2, 3, 4));
        guests.update(detached);
        var saved = guests.get(7).orElseThrow();
        assertEquals(detached.summary(), saved.summary());
        assertEquals("opaque-a", saved.passwordHash());
        assertEquals("opaque-b", saved.allowedAddresses());
    }

    @Test void bulkEditsDistinguishEmptyAndNullNames() throws SQLException {
        var a = new GuestEntity();
        var b = new GuestEntity();
        guests.addAll(List.of(a, b));
        b.setUsername("");
        guests.updateAll(List.of(b, a));
        var all = guests.getAll();
        assertEquals(List.of(a.summary(), b.summary()), all.stream().map(GuestEntity::summary).toList());
        guests.deleteAll(all);
        assertTrue(guests.get(1).isEmpty());
        assertTrue(guests.getAll().isEmpty());
    }

    @Test void invalidTickRollsBackEarlierInsert() throws SQLException {
        var a = new GuestEntity();
        var b = new GuestEntity();
        b.setAccessExpiration(LocalDateTime.of(2024, 1, 1, 0, 0, 0, 1));
        assertThrows(SQLDataException.class, () -> guests.addAll(List.of(a, b)));
        assertEquals(0, a.getId());
        assertTrue(guests.getAll().isEmpty());
    }

    @Test void rejectsInvalidStoredExpiration() throws SQLException {
        seed("not-a-date");
        assertThrows(SQLDataException.class, () -> guests.get(7));
        assertThrows(SQLDataException.class, guests::getAll);
    }
}
