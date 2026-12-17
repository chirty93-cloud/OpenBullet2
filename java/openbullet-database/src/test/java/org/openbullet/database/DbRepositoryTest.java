package org.openbullet.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLDataException;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;

class DbRepositoryTest {
    private static class Note extends Entity {
        String title;
        Integer folder;

        Note(String title) {
            this.title = title;
        }
    }

    private static class Notes extends DbRepository<Note> {
        Notes(SqliteDatabase database, String table, String... columns) {
            super(database, table, columns);
        }

        @Override protected Note readFields(ResultSet row) throws SQLException {
            var note = new Note(SqliteValues.readText(row, 1));
            note.folder = EntityIds.readNullable(row, 2);
            return note;
        }

        @Override protected void bindFields(PreparedStatement sql, Note note) throws SQLException {
            SqliteValues.bindText(sql, 1, note.title);
            EntityIds.bindNullable(sql, 2, note.folder);
        }
    }

    @TempDir Path directory;
    private SqliteDatabase database;
    private IRepository<Note> notes;

    @BeforeEach void setup() throws Exception {
        database = new SqliteDatabase(Files.createFile(directory.resolve("notes.db")));
        database.transaction(db -> {
            try (var sql = db.createStatement()) {
                sql.execute("CREATE TABLE folders(Id INTEGER PRIMARY KEY)");
                sql.execute("INSERT INTO folders VALUES(1)");
                sql.execute("""
                        CREATE TABLE notes(Id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL UNIQUE,
                        folder INTEGER REFERENCES folders(Id) DEFERRABLE INITIALLY DEFERRED)
                        """);
            }
            return null;
        });
        notes = new Notes(database, "notes", "title", "folder");
    }

    @Test void singleOperationsUseDetachedEntitiesAndBoundValues() throws Exception {
        var note = new Note("Łódź ' ? ;");
        assertTrue(notes.get(1).isEmpty());
        notes.add(note);
        assertEquals(1, note.getId());
        var copy = notes.get(1).orElseThrow();
        assertNotSame(note, copy);
        assertEquals(note.title, copy.title);
        copy.title = "new";
        assertEquals(note.title, notes.get(1).orElseThrow().title);
        notes.update(copy);
        assertEquals("new", notes.get(1).orElseThrow().title);
        notes.delete(copy);
        assertTrue(notes.getAll().isEmpty());
    }

    @Test void bulkOperationsPreserveKeysAndOrder() throws Exception {
        var first = new Note("a");
        var second = new Note("b");
        first.setId(42);
        notes.addAll(List.of(first, second));
        assertEquals(42, first.getId());
        assertEquals(43, second.getId());
        first.title = "one";
        second.title = "two";
        notes.updateAll(List.of(second, first));
        var all = notes.getAll();
        assertEquals(List.of("one", "two"), all.stream().map(n -> n.title).toList());
        assertThrows(UnsupportedOperationException.class, all::clear);
        notes.deleteAll(all);
        assertTrue(notes.getAll().isEmpty());
    }

    @Test void rejectedBatchLeavesNoRowsOrGeneratedKeys() throws Exception {
        var one = new Note("same");
        var two = new Note("same");
        var error = assertThrows(SQLException.class, () -> notes.addAll(List.of(one, two)));
        assertEquals(SqliteDatabase.Failure.CONSTRAINT, SqliteDatabase.classify(error));
        assertEquals(0, one.getId());
        assertEquals(0, two.getId());
        assertTrue(notes.getAll().isEmpty());
    }

    @Test void duplicateObjectDoesNotAcquireTwoGeneratedKeys() throws Exception {
        var note = new Note("one");
        assertThrows(IllegalArgumentException.class, () -> notes.addAll(List.of(note, note)));
        assertTrue(notes.getAll().isEmpty());
        assertEquals(0, note.getId());
    }

    @Test void attachUsesExistingForeignKeyAndDefersExistenceCheckUntilCommit() throws Exception {
        var folder = new Entity();
        assertThrows(IllegalArgumentException.class, () -> notes.attach(folder));
        var note = new Note("linked");
        folder.setId(99);
        note.folder = notes.attach(folder);
        assertThrows(SQLException.class, () -> notes.add(note));
        assertEquals(0, note.getId());
        assertTrue(notes.getAll().isEmpty());
        folder.setId(1);
        note.folder = notes.attach(folder);
        notes.add(note);
        assertEquals(1, notes.get(note.getId()).orElseThrow().folder);
    }

    @Test void missingRowRollsBackEarlierUpdatesAndDeletes() throws Exception {
        var saved = new Note("initial");
        notes.add(saved);
        saved.title = "modified";
        var absent = new Note("absent");
        absent.setId(99);
        var batch = List.of(saved, absent);
        assertEquals("02000", assertThrows(SQLException.class, () -> notes.updateAll(batch)).getSQLState());
        assertEquals("02000", assertThrows(SQLException.class, () -> notes.deleteAll(batch)).getSQLState());
        assertEquals("initial", notes.get(saved.getId()).orElseThrow().title);
    }

    @Test void oversizedGeneratedIdRollsBackInsert() throws Exception {
        var last = new Note("last");
        last.setId(Integer.MAX_VALUE);
        notes.add(last);
        var next = new Note("overflow");
        assertThrows(SQLDataException.class, () -> notes.add(next));
        assertEquals(0, next.getId());
        assertEquals(1, notes.getAll().size());
    }

    @Test void interruptionDuringBatchRollsBack() throws Exception {
        var first = new Note("one");
        var second = new Note("two");
        Iterable<Note> batch = () -> List.of(first, second).stream().peek(n -> {
            if (n == second) Thread.currentThread().interrupt();
        }).iterator();
        try {
            assertThrows(CancellationException.class, () -> notes.addAll(batch));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        assertEquals(0, first.getId());
        assertTrue(notes.getAll().isEmpty());
    }

    @Test void validatesIdentifiersAndEmptyBatches() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new Notes(database, "notes;", "title"));
        assertThrows(IllegalArgumentException.class, () -> new Notes(database, "notes", "title", "TITLE"));
        assertThrows(IllegalArgumentException.class, () -> new Notes(database, "notes", "id"));
        assertThrows(IllegalArgumentException.class, () -> new Notes(database, "notes"));
        notes.addAll(List.of());
        notes.updateAll(List.of());
        notes.deleteAll(List.of());
        assertTrue(notes.getAll().isEmpty());
    }
}
