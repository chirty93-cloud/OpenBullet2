package org.openbullet.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLDataException;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.database.SqliteDatabase.Failure.*;

class SqliteDatabaseTest {
    @TempDir Path directory;
    private SqliteDatabase database;

    @BeforeEach void setup() throws Exception {
        database = new SqliteDatabase(Files.createFile(directory.resolve("Łódź #1%.db")), 0);
        database.transaction(db -> {
            execute(db, "CREATE TABLE notes (id INTEGER PRIMARY KEY)");
            execute(db, "CREATE TABLE links (note INTEGER REFERENCES notes(id) DEFERRABLE INITIALLY DEFERRED)");
            return null;
        });
    }

    private static int execute(Connection db, String sql) throws SQLException {
        try (var statement = db.createStatement()) {
            return statement.executeUpdate(sql);
        }
    }

    private static int number(Connection db, String sql) throws SQLException {
        try (var statement = db.createStatement(); var rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }

    private int count() throws SQLException {
        return database.read(db -> number(db, "SELECT count(*) FROM notes"));
    }

    @Test void commitsAndClosesConnection() throws SQLException {
        var handle = new AtomicReference<Connection>();
        int result = database.transaction(db -> {
            handle.set(db);
            assertFalse(db.getAutoCommit());
            assertEquals(1, number(db, "PRAGMA foreign_keys"));
            assertEquals(0, number(db, "PRAGMA trusted_schema"));
            return execute(db, "INSERT INTO notes VALUES (1)");
        });
        assertTrue(handle.get().isClosed());
        assertEquals(1, result);
        assertEquals(1, count());
    }

    @Test void readCannotWrite() throws SQLException {
        var error = assertThrows(SQLException.class,
                () -> database.read(db -> execute(db, "INSERT INTO notes VALUES (1)")));
        assertEquals(READ_ONLY, SqliteDatabase.classify(error));
        assertEquals(0, count());
    }

    @Test void neverCreatesMissingFile() {
        var path = directory.resolve("absent.db");
        var absent = new SqliteDatabase(path);
        assertThrows(SQLException.class, () -> absent.read(db -> null));
        var error = assertThrows(SQLException.class, () -> absent.transaction(db -> null));
        assertEquals(CANNOT_OPEN, SqliteDatabase.classify(error));
        assertFalse(Files.exists(path));
    }

    @Test void rollsBackEntireTransactionOnDuplicateKey() throws SQLException {
        var error = assertThrows(SQLException.class, () -> database.transaction(db -> {
            execute(db, "INSERT INTO notes VALUES (1)");
            return execute(db, "INSERT INTO notes VALUES (1)");
        }));
        assertEquals(CONSTRAINT, SqliteDatabase.classify(error));
        assertEquals(0, count());
    }

    @Test void rollsBackWhenDeferredConstraintFailsAtCommit() throws SQLException {
        var error = assertThrows(SQLException.class, () -> database.transaction(db -> {
            execute(db, "INSERT INTO notes VALUES (1)");
            assertEquals(1, execute(db, "INSERT INTO links VALUES (2)"));
            return null;
        }));
        assertEquals(CONSTRAINT, SqliteDatabase.classify(error));
        assertEquals(0, count());
    }

    @Test void propagatesApplicationFailureAndReleasesWriter() throws SQLException {
        var original = new IllegalStateException();
        assertSame(original, assertThrows(IllegalStateException.class, () -> database.transaction(db -> {
            execute(db, "INSERT INTO notes VALUES (1)");
            throw original;
        })));
        assertEquals(0, count());
        database.transaction(db -> execute(db, "INSERT INTO notes VALUES (1)"));
        assertEquals(1, count());
    }

    @Test void rollbackFailureDoesNotHideOriginalConstraint() throws SQLException {
        var error = assertThrows(SQLException.class, () -> database.transaction(db -> {
            execute(db, "INSERT INTO notes VALUES (1)");
            // SQLite itself ends the transaction before JDBC gets to roll it back.
            return execute(db, "INSERT OR ROLLBACK INTO notes VALUES (1)");
        }));
        assertEquals(CONSTRAINT, SqliteDatabase.classify(error));
        assertInstanceOf(SQLException.class, error.getSuppressed()[0]);
        assertEquals(0, count());
    }

    @Test void writerContentionDoesNotReplayWork() throws SQLException {
        var attempts = new AtomicInteger();
        database.transaction(first -> {
            execute(first, "INSERT INTO notes VALUES (1)");
            var error = assertThrows(SQLException.class, () -> database.transaction(second -> {
                attempts.incrementAndGet();
                return execute(second, "INSERT INTO notes VALUES (2)");
            }));
            assertEquals(BUSY, SqliteDatabase.classify(error));
            assertEquals(0, count());
            return null;
        });
        assertEquals(1, attempts.get());
        assertEquals(1, count());
    }

    @Test void rejectsInvalidDatabase() throws IOException {
        var file = Files.writeString(directory.resolve("invalid.db"), "invalid SQLite file content");
        var error = assertThrows(SQLException.class, () -> new SqliteDatabase(file)
                .read(db -> number(db, "SELECT count(*) FROM sqlite_schema")));
        assertEquals(INVALID_DATABASE, SqliteDatabase.classify(error));
    }

    @Test void preservesMappingErrorsAndDoesNotGuessFromMessages() {
        assertEquals(DATA, SqliteDatabase.classify(new SQLDataException("outside range")));
        assertEquals(OTHER, SqliteDatabase.classify(new SQLException("SQLITE_BUSY")));
        assertThrows(IllegalArgumentException.class, () -> new SqliteDatabase(directory, -1));
    }
}
