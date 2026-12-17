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
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseRecoveryTest {
    @TempDir Path directory;
    private Path live;
    private Path backup;
    private String digest;
    private DatabaseSchema schema;
    private int indexOffset;

    @BeforeEach void seed() throws Exception {
        live = directory.resolve("recovery.db");
        backup = directory.resolve("verified.db");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + live.toUri().toASCIIString());
             var sql = db.createStatement()) {
            sql.execute("CREATE TABLE folders(id INTEGER PRIMARY KEY)");
            sql.execute("INSERT INTO folders VALUES (1)");
            sql.execute("CREATE TABLE notes(id INTEGER PRIMARY KEY, folder REFERENCES folders(id), revision INTEGER, payload BLOB)");
            sql.execute("""
                    WITH RECURSIVE seq(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM seq WHERE n<200)
                    INSERT INTO notes SELECT n, 1, 1, zeroblob(4096) FROM seq
                    """);
            sql.execute("CREATE INDEX by_revision ON notes(revision)");
            try (var row = sql.executeQuery("""
                    SELECT (rootpage-1)*page_size FROM sqlite_schema, pragma_page_size
                    WHERE name='by_revision'
                    """)) {
                assertTrue(row.next());
                indexOffset = row.getInt(1);
            }
        }
        schema = DatabaseBackup.inspectSchema(live);
        digest = DatabaseBackup.save(live, backup);
    }

    private void crash(String when) throws Exception {
        var launcher = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
        var log = directory.resolve("writer.log");
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var child = new ProcessBuilder(launcher.toString(), "--enable-native-access=ALL-UNNAMED",
                "-cp", classpath, CrashWriter.class.getName(), when)
                .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(child.waitFor(30, TimeUnit.SECONDS), "Writer did not reach crash point");
            assertEquals(when.equals("before") ? CrashWriter.BEFORE_COMMIT : CrashWriter.AFTER_COMMIT,
                    child.exitValue(), Files.readString(log));
        } finally {
            if (child.isAlive()) child.destroyForcibly().waitFor();
        }
    }

    private void checkRecovered(int revision, int count) throws Exception {
        var database = new SqliteDatabase(live);
        // Open read-write so SQLite can replay a hot rollback journal before the first query.
        database.transaction(db -> {
            try (var sql = db.createStatement()) {
                try (var rows = sql.executeQuery("PRAGMA integrity_check")) {
                    assertTrue(rows.next());
                    assertEquals("ok", rows.getString(1));
                    assertFalse(rows.next());
                }
                try (var rows = sql.executeQuery("PRAGMA foreign_key_check")) {
                    assertFalse(rows.next());
                }
                try (var rows = sql.executeQuery("SELECT id, revision, payload FROM notes ORDER BY id")) {
                    for (int id = 1; id <= count; id++) {
                        assertTrue(rows.next());
                        assertEquals(id, rows.getInt(1));
                        assertEquals(revision, rows.getInt(2));
                        assertArrayEquals(new byte[revision == 1 ? 4096 : 4097], rows.getBytes(3));
                    }
                    assertFalse(rows.next());
                }
                sql.execute("INSERT INTO folders VALUES (2)");
            }
            return null;
        });
        int folders = database.read(db -> {
            try (var sql = db.createStatement(); var rows = sql.executeQuery("SELECT count(*) FROM folders")) {
                assertTrue(rows.next());
                return rows.getInt(1);
            }
        });
        assertEquals(2, folders);
        DatabaseBackup.verify(backup, digest);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DELETE", "WAL"})
    void interruptedTransactionLeavesOnlyCommittedRows(String mode) throws Exception {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + live.toUri().toASCIIString());
             var sql = db.createStatement(); var row = sql.executeQuery("PRAGMA journal_mode=" + mode)) {
            assertTrue(row.next());
            assertTrue(mode.equalsIgnoreCase(row.getString(1)));
        }
        var original = Files.readAllBytes(live);
        crash("before");
        var sidecar = Path.of(live + (mode.equals("WAL") ? "-wal" : "-journal"));
        assertTrue(Files.size(sidecar) > 512);
        if (mode.equals("DELETE")) assertFalse(Arrays.equals(original, Files.readAllBytes(live)));
        var pending = Files.readAllBytes(sidecar);
        assertThrows(IOException.class, () -> DatabaseBackup.restore(backup, digest, live, schema));
        assertArrayEquals(pending, Files.readAllBytes(sidecar));
        checkRecovered(1, 200);
    }

    @Test void committedWalSurvivesProcessExitBeforeCheckpoint() throws Exception {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + live.toUri().toASCIIString());
             var sql = db.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
        }
        var original = Files.readAllBytes(live);
        crash("after");
        assertTrue(Files.size(Path.of(live + "-wal")) > 512);
        assertArrayEquals(original, Files.readAllBytes(live));
        checkRecovered(2, 201);
    }

    @ParameterizedTest
    @ValueSource(strings = {"truncate", "index"})
    void rejectsDamagedCopyAndRecoversDamagedLiveFile(String damage) throws Exception {
        var bytes = Files.readAllBytes(live);
        if (damage.equals("truncate")) bytes = Arrays.copyOf(bytes, bytes.length / 2);
        else bytes[indexOffset] = 0; // Invalid B-tree page type, with the database header intact.
        var broken = Files.write(directory.resolve("broken.db"), bytes);
        String matchingHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        var original = Files.readAllBytes(live);
        assertThrows(SQLException.class, () -> DatabaseBackup.restore(broken, matchingHash, live, schema));
        assertArrayEquals(original, Files.readAllBytes(live));

        Files.write(live, bytes);
        var retained = DatabaseBackup.restore(backup, digest, live, schema).orElseThrow();
        assertArrayEquals(bytes, Files.readAllBytes(retained));
        assertEquals(-1, Files.mismatch(backup, live));
        assertEquals(schema, DatabaseBackup.inspectSchema(live));
        checkRecovered(1, 200);
    }
}
