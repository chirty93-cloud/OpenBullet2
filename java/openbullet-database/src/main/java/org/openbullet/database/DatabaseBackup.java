package org.openbullet.database;

import org.sqlite.SQLiteConnection;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

/** SQLite snapshots in trusted local directories. Callers must stop all database users before restore. */
public final class DatabaseBackup {
    private DatabaseBackup() {}

    /** Publishes a new standalone SQLite file and returns its SHA-256 in hexadecimal. */
    public static synchronized String save(Path database, Path backup) throws IOException, SQLException {
        return publishSnapshot(database, backup, null);
    }

    static synchronized String publishSnapshot(Path database, Path backup, DatabaseMigration plan)
            throws IOException, SQLException {
        requireFile(database);
        if (!Files.notExists(backup, NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(backup.toString());
        requireStandalone(backup);
        Path temp = temporaryFile(backup);
        try {
            snapshot(database, temp);
            if (plan != null) {
                plan.applyTo(temp);
                force(temp);
                checkDatabase(temp);
            }
            String digest = sha256(temp);
            // Publish without a window in which another process's file could be overwritten.
            Files.createLink(backup, temp);
            return digest;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Returns the SHA-256 of the encrypted file. The SQLite staging file stays beside the source. */
    public static synchronized String saveEncrypted(Path database, Path backup, char[] password)
            throws IOException, SQLException {
        requireFile(database);
        if (!Files.notExists(backup, NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(backup.toString());
        requireStandalone(backup);
        Path plain = temporaryFile(database);
        try {
            snapshot(database, plain);
            Path encrypted = temporaryFile(backup);
            try {
                DatabaseCipher.encrypt(plain, encrypted, password);
                force(encrypted);
                String digest = sha256(encrypted);
                Files.createLink(backup, encrypted);
                return digest;
            } finally {
                Files.deleteIfExists(encrypted);
            }
        } finally {
            Files.deleteIfExists(plain);
        }
    }

    /** Authenticate all encrypted segments without writing plaintext. SQL checks run on save and restore. */
    public static synchronized void verifyEncrypted(Path backup, char[] password) throws IOException {
        requireFile(backup);
        requireStandalone(backup);
        DatabaseCipher.decrypt(backup, OutputStream.nullOutputStream(), password);
    }

    private static void snapshot(Path database, Path temp) throws IOException, SQLException {
        // The SQLite backup API includes committed WAL pages and preserves implicit row IDs.
        try (var source = DriverManager.getConnection(url(database) + "?mode=ro")) {
            int status = source.unwrap(SQLiteConnection.class).getDatabase()
                    .backup("main", temp.toString(), null);
            if (status != 0) throw new SQLException("SQLite backup returned status " + status);
        }
        force(temp);
        checkDatabase(temp);
    }

    /** Capture a trusted, standalone reference schema with no active database users. */
    public static synchronized DatabaseSchema inspectSchema(Path reference) throws IOException, SQLException {
        requireFile(reference);
        checkDatabase(reference);
        return readSchema(reference);
    }

    private static DatabaseSchema readSchema(Path reference) throws SQLException {
        try (var db = DriverManager.getConnection(url(reference) + "?mode=ro&immutable=1");
             var sql = db.createStatement()) {
            sql.execute("PRAGMA trusted_schema=OFF");
            return DatabaseSchema.read(sql);
        }
    }

    /** The digest must come from a trusted source separate from the backup. */
    public static synchronized void verify(Path backup, String expectedSha256) throws IOException, SQLException {
        requireFile(backup);
        requireStandalone(backup);
        if (!sha256(backup).equalsIgnoreCase(expectedSha256)) throw new IOException("Backup SHA-256 mismatch");
        checkDatabase(backup);
    }

    /**
     * Offline only. Verifies the exact bytes staged for replacement. Returns the path of the
     * previous file, if any, even when it was too damaged to open in SQLite.
     */
    public static synchronized Optional<Path> restore(Path backup, String expectedSha256, Path database)
            throws IOException, SQLException {
        return restoreChecked(backup, expectedSha256, database, null);
    }

    /** Require the staged database to match the trusted schema before creating any rollback copy. */
    public static synchronized Optional<Path> restore(Path backup, String expectedSha256, Path database,
            DatabaseSchema expected) throws IOException, SQLException {
        return restoreChecked(backup, expectedSha256, database, Objects.requireNonNull(expected));
    }

    private static Optional<Path> restoreChecked(Path backup, String expectedSha256, Path database,
            DatabaseSchema expected) throws IOException, SQLException {
        boolean replacing = checkDestination(backup, database);
        Path temp = temporaryFile(database);
        try {
            copy(backup, temp);
            force(temp);
            verify(temp, expectedSha256);
            if (expected != null) expected.requireMatch(readSchema(temp));
            return install(temp, database, replacing, ".db", DatabaseBackup::copy);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Offline restore. The previous database is encrypted with the same password before replacement. */
    public static synchronized Optional<Path> restoreEncrypted(Path backup, char[] password, Path database)
            throws IOException, SQLException {
        return restoreEncryptedChecked(backup, password, database, null);
    }

    /** Require the staged database to match the trusted schema before creating any rollback copy. */
    public static synchronized Optional<Path> restoreEncrypted(Path backup, char[] password, Path database,
            DatabaseSchema expected) throws IOException, SQLException {
        return restoreEncryptedChecked(backup, password, database, Objects.requireNonNull(expected));
    }

    private static Optional<Path> restoreEncryptedChecked(Path backup, char[] password, Path database,
            DatabaseSchema expected) throws IOException, SQLException {
        boolean replacing = checkDestination(backup, database);
        Path temp = temporaryFile(database);
        try {
            try (var output = Files.newOutputStream(temp)) {
                DatabaseCipher.decrypt(backup, output, password);
            }
            force(temp);
            checkDatabase(temp);
            if (expected != null) expected.requireMatch(readSchema(temp));
            return install(temp, database, replacing, ".db.enc",
                    (source, target) -> DatabaseCipher.encrypt(source, target, password));
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static boolean checkDestination(Path backup, Path database) throws IOException {
        requireFile(backup);
        requireStandalone(backup);
        requireStandalone(database);
        boolean replacing = !Files.notExists(database, NOFOLLOW_LINKS);
        if (replacing) {
            if (!Files.isRegularFile(database, NOFOLLOW_LINKS)) {
                throw new IOException("Destination must be a regular file");
            }
            if (Files.isSameFile(backup, database)) throw new IOException("Backup and destination are identical");
        }
        return replacing;
    }

    @FunctionalInterface
    private interface RollbackWriter {
        void write(Path source, Path target) throws IOException;
    }

    private static Optional<Path> install(Path temp, Path database, boolean replacing, String suffix,
                                          RollbackWriter writer) throws IOException {
        Optional<Path> previous = Optional.empty();
        if (replacing) {
            Path rollback = Files.createTempFile(temp.getParent(), "before-restore-", suffix);
            try {
                writer.write(database, rollback);
                force(rollback);
            } catch (IOException | RuntimeException ex) {
                Files.deleteIfExists(rollback);
                throw ex;
            }
            previous = Optional.of(rollback);
        }
        requireStandalone(database);
        if (replacing) {
            Files.move(temp, database, ATOMIC_MOVE, REPLACE_EXISTING);
        } else {
            Files.createLink(database, temp);
        }
        return previous;
    }

    private static Path temporaryFile(Path target) throws IOException {
        return Files.createTempFile(target.toAbsolutePath().getParent(), ".sqlite-", ".tmp");
    }

    private static void copy(Path source, Path target) throws IOException {
        try (var out = Files.newOutputStream(target)) {
            Files.copy(source, out);
        }
    }

    private static void force(Path path) throws IOException {
        try (var channel = FileChannel.open(path, WRITE)) {
            channel.force(true);
        }
    }

    private static void requireFile(Path path) throws IOException {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) == 0) {
            throw new IOException("Expected a nonempty regular file: " + path);
        }
    }

    private static void requireStandalone(Path path) throws IOException {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String suffix : List.of("-wal", "-shm", "-journal")) {
            if (name.endsWith(suffix)) throw new IOException("Reserved SQLite sidecar name");
            if (!Files.notExists(path.resolveSibling(path.getFileName() + suffix), NOFOLLOW_LINKS)) {
                throw new IOException("SQLite sidecar present: " + suffix);
            }
        }
    }

    private static String url(Path path) {
        return "jdbc:sqlite:" + path.toAbsolutePath().toUri().toASCIIString();
    }

    private static void checkDatabase(Path path) throws IOException, SQLException {
        requireStandalone(path);
        try (var db = DriverManager.getConnection(url(path) + "?mode=ro&immutable=1");
             var sql = db.createStatement()) {
            sql.execute("PRAGMA trusted_schema=OFF");
            try (var rows = sql.executeQuery("PRAGMA integrity_check")) {
                if (!rows.next() || !"ok".equals(rows.getString(1)) || rows.next()) {
                    throw new SQLException("SQLite integrity check failed");
                }
            }
            try (var rows = sql.executeQuery("PRAGMA foreign_key_check")) {
                if (rows.next()) throw new SQLException("SQLite foreign key violation");
            }
            try (var rows = sql.executeQuery("""
                    SELECT 1 FROM sqlite_schema
                    WHERE type='table' AND name NOT GLOB 'sqlite_*' LIMIT 1
                    """)) {
                if (!rows.next()) throw new SQLException("No application tables found");
            }
        }
    }

    private static String sha256(Path path) throws IOException {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var in = new DigestInputStream(Files.newInputStream(path), digest)) {
                in.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
