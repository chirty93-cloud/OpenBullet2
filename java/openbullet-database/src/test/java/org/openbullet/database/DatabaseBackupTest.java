package org.openbullet.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseBackupTest {
    @TempDir Path directory;
    private Path live;
    private Path backup;

    private static Connection open(Path file) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString());
    }

    @BeforeEach
    void prepare() throws Exception {
        live = directory.resolve("Łódź #1.db");
        backup = directory.resolve("kopia ą.db");
        try (var db = open(live); var sql = db.createStatement()) {
            sql.execute("PRAGMA user_version=42");
            sql.execute("CREATE TABLE folders(id INTEGER PRIMARY KEY)");
            sql.execute("INSERT INTO folders VALUES(1)");
            sql.execute("CREATE TABLE notes(folder REFERENCES folders(id), title TEXT, data BLOB, edited TEXT)");
            sql.execute("INSERT INTO notes(rowid,folder,title,data) VALUES(89,1,'Żółć',X'00FF')");
            sql.execute("CREATE INDEX title_index ON notes(title)");
        }
    }

    private static String hash(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }

    @Test
    void includesCommittedWalAndExcludesPendingTransaction() throws Exception {
        Path recovered = directory.resolve("recovered.db");
        try (var db = open(live); var sql = db.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("PRAGMA wal_autocheckpoint=0");
            sql.execute("INSERT INTO folders VALUES(2)");
            db.setAutoCommit(false);
            sql.execute("INSERT INTO folders VALUES(3)");
            assertTrue(Files.size(Path.of(live + "-wal")) > 0);
            String digest = DatabaseBackup.save(live, backup);
            assertEquals(hash(backup), digest);
            DatabaseBackup.verify(backup, digest);
            assertTrue(DatabaseBackup.restore(backup, digest, recovered).isEmpty());
            db.rollback();
        }
        try (var db = open(recovered); var sql = db.createStatement();
             var rows = sql.executeQuery("SELECT count(*), max(id) FROM folders")) {
            assertTrue(rows.next());
            assertEquals(2, rows.getInt(1));
            assertEquals(2, rows.getInt(2));
        }
    }

    @Test
    void preservesSchemaVersionImplicitRowIdsUnicodeNullsAndBlobs() throws Exception {
        String digest = DatabaseBackup.save(live, backup);
        Files.delete(live);
        assertTrue(DatabaseBackup.restore(backup, digest, live).isEmpty());
        try (var db = open(live); var sql = db.createStatement()) {
            try (var rows = sql.executeQuery("PRAGMA user_version")) {
                assertTrue(rows.next());
                assertEquals(42, rows.getInt(1));
            }
            try (var rows = sql.executeQuery("SELECT rowid, title, data, edited FROM notes INDEXED BY title_index")) {
                assertTrue(rows.next());
                assertEquals(89, rows.getInt(1));
                assertEquals("Żółć", rows.getString(2));
                assertArrayEquals(new byte[]{0, -1}, rows.getBytes(3));
                assertNull(rows.getString(4));
            }
        }
    }

    @Test
    void preservesLaterChangesForRollbackAndAllowsRepeatedRestore() throws Exception {
        String digest = DatabaseBackup.save(live, backup);
        try (var db = open(live); var sql = db.createStatement()) {
            sql.execute("DELETE FROM notes");
        }
        String changed = hash(live);
        Path previous = DatabaseBackup.restore(backup, digest, live).orElseThrow();
        assertEquals(changed, hash(previous));
        assertEquals(digest, hash(live));
        DatabaseBackup.restore(backup, digest, live);
        assertEquals(digest, hash(live));
        DatabaseBackup.restore(previous, changed, live);
        assertEquals(changed, hash(live));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "damaged"})
    void recoversFromCorruptionAndRetainsDamagedFile(String broken) throws Exception {
        String digest = DatabaseBackup.save(live, backup);
        Files.writeString(live, broken);
        var old = DatabaseBackup.restore(backup, digest, live).orElseThrow();
        assertEquals(broken, Files.readString(old));
        assertEquals(digest, hash(live));
    }

    @Test
    void refusesInvalidDigestOrMalformedSnapshotBeforeReplacement() throws Exception {
        String digest = DatabaseBackup.save(live, backup);
        String original = hash(live);
        Files.writeString(backup, "broken");
        assertThrows(IOException.class, () -> DatabaseBackup.restore(backup, digest, live));
        assertThrows(SQLException.class, () -> DatabaseBackup.restore(backup, hash(backup), live));
        assertEquals(original, hash(live));
        try (var entries = Files.list(directory)) {
            assertEquals(2, entries.count());
        }
    }

    @Test
    void rejectsBrokenForeignKeysBeforePublishing() throws Exception {
        try (var db = open(live); var sql = db.createStatement()) {
            sql.execute("PRAGMA foreign_keys=OFF");
            sql.execute("DELETE FROM folders");
        }
        assertThrows(SQLException.class, () -> DatabaseBackup.save(live, backup));
        assertFalse(Files.exists(backup));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-wal", "-shm", "-journal"})
    void refusesOutstandingSidecars(String suffix) throws Exception {
        var digest = DatabaseBackup.save(live, backup);
        String original = hash(live);
        Files.writeString(Path.of(live + suffix), "keep");
        assertThrows(IOException.class, () -> DatabaseBackup.restore(backup, digest, live));
        assertEquals(original, hash(live));
        Files.writeString(Path.of(backup + suffix), "keep");
        assertThrows(IOException.class, () -> DatabaseBackup.verify(backup, digest));
    }

    @Test
    void neverOverwritesExistingBackupOrCreatesMissingSource() throws Exception {
        Files.writeString(backup, "keep");
        assertThrows(IOException.class, () -> DatabaseBackup.save(live, backup));
        assertEquals("keep", Files.readString(backup));
        Files.delete(live);
        assertThrows(IOException.class, () -> DatabaseBackup.save(live, directory.resolve("new.db")));
        assertFalse(Files.exists(live));
    }

    @Test
    void refusesSelfRestore() throws Exception {
        assertThrows(IOException.class, () -> DatabaseBackup.restore(live, hash(live), live));
    }

    @Test
    void refusesToCreateFilesUnderReservedJournalNames() throws Exception {
        Path journal = Path.of(live + "-wal");
        assertThrows(IOException.class, () -> DatabaseBackup.save(live, journal));
        String digest = DatabaseBackup.save(live, backup);
        assertThrows(IOException.class, () -> DatabaseBackup.restore(backup, digest, journal));
        assertFalse(Files.exists(journal));
    }

    @Test
    void rejectsDatabaseWithoutApplicationTables() throws Exception {
        try (var db = open(live); var sql = db.createStatement()) {
            sql.execute("DROP TABLE notes");
            sql.execute("DROP TABLE folders");
        }
        assertThrows(SQLException.class, () -> DatabaseBackup.save(live, backup));
        assertFalse(Files.exists(backup));
    }
}
