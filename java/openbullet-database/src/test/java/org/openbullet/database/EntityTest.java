package org.openbullet.database;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLDataException;
import java.sql.SQLException;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class EntityTest {
    private Connection db;

    @BeforeEach void open() throws SQLException {
        db = DriverManager.getConnection("jdbc:sqlite::memory:");
    }

    @AfterEach void close() throws SQLException {
        db.close();
    }

    @Test void generatedKeyDoesNotChangeObjectIdentity() throws SQLException {
        class Note extends Entity {}
        var note = new Note();
        assertEquals(0, note.getId());
        var tracked = new HashSet<Entity>();
        tracked.add(note);
        try (var sql = db.createStatement()) {
            sql.execute("CREATE TABLE notes (Id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT)");
            try (var row = sql.executeQuery("INSERT INTO notes DEFAULT VALUES RETURNING Id")) {
                assertTrue(row.next());
                note.setId(EntityIds.read(row, 1));
                assertEquals(1, note.getId());
            }
        }
        assertTrue(tracked.contains(note));
        var other = new Note();
        other.setId(note.getId());
        assertNotEquals(note, other);
    }

    @ParameterizedTest
    @ValueSource(ints = {Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE})
    void roundTripsExplicitKeys(int id) throws SQLException {
        var entity = new Entity();
        entity.setId(id);
        try (var sql = db.prepareStatement("SELECT ?, ?")) {
            EntityIds.bind(sql, 1, entity.getId());
            EntityIds.bindNullable(sql, 2, id);
            try (var row = sql.executeQuery()) {
                assertTrue(row.next());
                assertEquals(id, EntityIds.read(row, 1));
                assertEquals(id, EntityIds.readNullable(row, 2));
            }
        }
    }

    @Test void nullReferenceIsDistinctFromZeroAndInvalidForPrimaryKey() throws SQLException {
        try (var sql = db.prepareStatement("SELECT ?, ?")) {
            EntityIds.bindNullable(sql, 1, null);
            EntityIds.bind(sql, 2, 0);
            try (var row = sql.executeQuery()) {
                assertTrue(row.next());
                assertNull(EntityIds.readNullable(row, 1));
                assertEquals("22004", assertThrows(SQLDataException.class, () -> EntityIds.read(row, 1)).getSQLState());
                assertEquals(0, EntityIds.read(row, 2));
            }
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {Long.MIN_VALUE, -2147483649L, 2147483648L, Long.MAX_VALUE})
    void rejectsOverflowInsteadOfTruncating(long id) throws SQLException {
        try (var sql = db.prepareStatement("SELECT ?")) {
            sql.setLong(1, id);
            try (var row = sql.executeQuery()) {
                assertTrue(row.next());
                var error = assertThrows(SQLDataException.class, () -> EntityIds.read(row, 1));
                assertEquals("22003", error.getSQLState());
            }
        }
    }

    @Test void rejectsNumericStringsRealsAndBlobs() throws SQLException {
        try (var sql = db.createStatement();
             var row = sql.executeQuery("SELECT '42', 42.0, 42.5, x'3432'")) {
            assertTrue(row.next());
            for (int column : new int[]{1, 2, 3, 4}) {
                var error = assertThrows(SQLDataException.class, () -> EntityIds.readNullable(row, column));
                assertEquals("22005", error.getSQLState());
            }
        }
    }
}
