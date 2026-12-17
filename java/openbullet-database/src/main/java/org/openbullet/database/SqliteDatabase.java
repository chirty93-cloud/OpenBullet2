package org.openbullet.database;

import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteErrorCode;
import org.sqlite.SQLiteException;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLDataException;
import java.sql.SQLException;

/** One connection per operation on an existing, trusted SQLite file. */
public final class SqliteDatabase {
    private final String url;
    private final int busyTimeoutMillis;

    public SqliteDatabase(Path path) {
        this(path, 3000);
    }

    public SqliteDatabase(Path path, int busyTimeoutMillis) {
        if (busyTimeoutMillis < 0) throw new IllegalArgumentException("Negative SQLite busy timeout");
        this.url = "jdbc:sqlite:" + path.toAbsolutePath().toUri().toASCIIString();
        this.busyTimeoutMillis = busyTimeoutMillis;
    }

    /** Close statements and return detached values. Do not retain, close or commit the connection. */
    @FunctionalInterface
    public interface Work<T> {
        T run(Connection db) throws SQLException;
    }

    public <T> T read(Work<T> work) throws SQLException {
        return execute("?mode=ro", work);
    }

    /** SQLite pins the snapshot on the first read and releases it when the connection closes. */
    <T> T readSnapshot(Work<T> work) throws SQLException {
        return read(db -> {
            db.setAutoCommit(false);
            return work.run(db);
        });
    }

    /** Only for a standalone, closed file already checked for SQLite sidecars. */
    <T> T readImmutable(Work<T> work) throws SQLException {
        return execute("?mode=ro&immutable=1", work);
    }

    /** Commit once on success. Never replay a callback, even after a lock timeout. */
    public <T> T transaction(Work<T> work) throws SQLException {
        return execute("?mode=rw", db -> {
            db.setAutoCommit(false);
            try {
                T result = work.run(db);
                db.commit();
                return result;
            } catch (SQLException | RuntimeException | Error failure) {
                try {
                    db.rollback();
                } catch (SQLException | RuntimeException rollback) {
                    failure.addSuppressed(rollback);
                }
                throw failure;
            }
        });
    }

    private <T> T execute(String mode, Work<T> work) throws SQLException {
        var config = new SQLiteConfig();
        config.setBusyTimeout(busyTimeoutMillis);
        config.enforceForeignKeys(true);
        try (var db = DriverManager.getConnection(url + mode, config.toProperties())) {
            try (var sql = db.createStatement()) {
                sql.execute("PRAGMA trusted_schema=OFF");
            }
            return work.run(db);
        }
    }

    public enum Failure {
        BUSY, LOCKED, READ_ONLY, CONSTRAINT, CANNOT_OPEN, INVALID_DATABASE, IO, FULL, DATA, OTHER
    }

    /** Classify primary and extended driver codes without parsing or exposing SQL messages. */
    public static Failure classify(SQLException failure) {
        if (failure instanceof SQLDataException) return Failure.DATA;
        if (!(failure instanceof SQLiteException sqlite)) return Failure.OTHER;
        // SQLite encodes the primary result in the low byte of every extended result code.
        return switch (SQLiteErrorCode.getErrorCode(sqlite.getResultCode().code & 0xff)) {
            case SQLITE_BUSY -> Failure.BUSY;
            case SQLITE_LOCKED -> Failure.LOCKED;
            case SQLITE_READONLY -> Failure.READ_ONLY;
            case SQLITE_IOERR -> Failure.IO;
            case SQLITE_CORRUPT, SQLITE_NOTADB -> Failure.INVALID_DATABASE;
            case SQLITE_FULL -> Failure.FULL;
            case SQLITE_CANTOPEN -> Failure.CANNOT_OPEN;
            case SQLITE_CONSTRAINT -> Failure.CONSTRAINT;
            default -> Failure.OTHER;
        };
    }
}
