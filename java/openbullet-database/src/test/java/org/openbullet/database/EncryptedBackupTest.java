package org.openbullet.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class EncryptedBackupTest {
    @TempDir Path directory;
    private Path live;
    private Path archive;
    private final char[] password = "test-only-Łódź".toCharArray();

    @BeforeEach
    void prepare() throws Exception {
        live = directory.resolve("live.db");
        archive = directory.resolve("snapshot.db.enc");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + live);
             var sql = db.createStatement()) {
            sql.execute("CREATE TABLE notes(title TEXT, data BLOB)");
            sql.execute("INSERT INTO notes VALUES('Łódź', X'00FF')");
        }
    }

    @Test
    void archivesCommittedWalPagesAndRestoresMultipleSegments() throws Exception {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + live);
             var sql = db.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("INSERT INTO notes VALUES('large', zeroblob(2500000))");
            db.setAutoCommit(false);
            sql.execute("DELETE FROM notes");
            String digest = DatabaseBackup.saveEncrypted(live, archive, password);
            assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(Files.readAllBytes(archive))), digest);
            db.rollback();
        }
        DatabaseBackup.verifyEncrypted(archive, password);
        Files.delete(live);
        assertTrue(DatabaseBackup.restoreEncrypted(archive, password, live).isEmpty());
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + live);
             var sql = db.createStatement();
             var rows = sql.executeQuery("SELECT title, length(data) FROM notes ORDER BY rowid")) {
            assertTrue(rows.next());
            assertEquals("Łódź", rows.getString(1));
            assertTrue(rows.next());
            assertEquals(2_500_000, rows.getInt(2));
        }
    }

    @Test
    void encryptsRollbackAndCanReapplyIt() throws Exception {
        DatabaseBackup.saveEncrypted(live, archive, password);
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + live);
             var sql = db.createStatement()) {
            sql.execute("DELETE FROM notes");
        }
        byte[] previous = Files.readAllBytes(live);
        var rollback = DatabaseBackup.restoreEncrypted(archive, password, live).orElseThrow();
        assertTrue(rollback.toString().endsWith(".db.enc"));
        assertFalse(Arrays.equals(previous, Files.readAllBytes(rollback)));
        DatabaseBackup.restoreEncrypted(rollback, password, live);
        assertArrayEquals(previous, Files.readAllBytes(live));
    }

    @Test
    void wrongPasswordOrHeaderDoesNotTouchLiveDatabase() throws Exception {
        DatabaseBackup.saveEncrypted(live, archive, password);
        var before = Files.readAllBytes(live);
        assertThrows(IOException.class, () -> DatabaseBackup.restoreEncrypted(archive, "wrong".toCharArray(), live));
        assertThrows(IOException.class, () -> DatabaseBackup.verifyEncrypted(live, password));
        assertArrayEquals(before, Files.readAllBytes(live));
        assertNoExtraFiles();
    }

    @Test
    void rejectsLateCorruptionAndTruncationAndCleansStagingFiles() throws Exception {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + live);
             var sql = db.createStatement()) {
            sql.execute("INSERT INTO notes VALUES('two segments', zeroblob(1200000))");
        }
        DatabaseBackup.saveEncrypted(live, archive, password);
        byte[] bytes = Files.readAllBytes(archive);
        byte[] original = Files.readAllBytes(live);
        bytes[bytes.length - 1] ^= 1;
        Files.write(archive, bytes);
        assertThrows(IOException.class, () -> DatabaseBackup.restoreEncrypted(archive, password, live));
        Files.write(archive, Arrays.copyOf(bytes, 20 + 1_048_576));
        assertThrows(IOException.class, () -> DatabaseBackup.verifyEncrypted(archive, password));
        assertArrayEquals(original, Files.readAllBytes(live));
        assertNoExtraFiles();
    }

    @Test
    void usesFreshSaltAndNeverOverwritesAnArchive() throws Exception {
        var other = directory.resolve("second.enc");
        DatabaseBackup.saveEncrypted(live, archive, password);
        var original = Files.readAllBytes(archive);
        DatabaseBackup.saveEncrypted(live, other, password);
        assertFalse(Arrays.equals(original, 4, 20, Files.readAllBytes(other), 4, 20));
        assertThrows(IOException.class, () -> DatabaseBackup.saveEncrypted(live, archive, password));
        assertArrayEquals(original, Files.readAllBytes(archive));
    }

    @Test
    void rejectsAnEmptyPasswordAndLeavesNoSnapshot() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> DatabaseBackup.saveEncrypted(live, archive, new char[0]));
        try (var files = Files.list(directory)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void rejectsAuthenticatedContentThatIsNotSqlite() throws Exception {
        var source = directory.resolve("broken");
        Files.writeString(source, "invalid SQLite");
        DatabaseCipher.encrypt(source, archive, password);
        Files.delete(source);
        var before = Files.readAllBytes(live);
        assertThrows(SQLException.class, () -> DatabaseBackup.restoreEncrypted(archive, password, live));
        assertArrayEquals(before, Files.readAllBytes(live));
        assertNoExtraFiles();
    }

    private void assertNoExtraFiles() throws IOException {
        try (var files = Files.list(directory)) {
            assertEquals(2, files.count());
        }
    }
}
