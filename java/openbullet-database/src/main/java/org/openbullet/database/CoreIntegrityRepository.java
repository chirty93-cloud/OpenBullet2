package org.openbullet.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/** Offline checks against a trusted schema. No entity contents leave the database. */
public final class CoreIntegrityRepository {
    private static final List<String> TABLES = List.of(
            "Guests", "Hits", "Jobs", "Proxies", "ProxyGroups", "Records", "Wordlists");
    private final SqliteDatabase database;

    public CoreIntegrityRepository(SqliteDatabase database) {
        this.database = Objects.requireNonNull(database);
    }

    /** Counts violations, not distinct rows. A schema mismatch fails before inspecting any keys. */
    public record Report(int tablesChecked, long invalidIds, long foreignKeyViolations) {
        public boolean valid() {
            return tablesChecked == TABLES.size() && invalidIds == 0 && foreignKeyViolations == 0;
        }
    }

    public Report inspect(DatabaseSchema expected) throws SQLException {
        Objects.requireNonNull(expected);
        return database.readSnapshot(db -> inspect(db, expected));
    }

    /** Include SQLite page and index checks in the same read snapshot as the key audit. */
    public Report inspectFull(DatabaseSchema expected) throws SQLException {
        Objects.requireNonNull(expected);
        return database.readSnapshot(db -> {
            try (var sql = db.createStatement(); var rows = sql.executeQuery("PRAGMA main.integrity_check")) {
                if (!rows.next() || !"ok".equals(rows.getString(1)) || rows.next()) {
                    throw new SQLException("SQLite integrity check failed");
                }
            }
            return inspect(db, expected);
        });
    }

    static Report inspect(Connection db, DatabaseSchema expected) throws SQLException {
        try (var sql = db.createStatement()) {
            expected.requireMatch(DatabaseSchema.read(sql));
            long invalid = 0;
            for (String table : TABLES) {
                try (var rows = sql.executeQuery("SELECT count(*) FROM main.[" + table + "]"
                        + " WHERE typeof(Id) <> 'integer' OR Id NOT BETWEEN -2147483648 AND 2147483647")) {
                    if (!rows.next()) throw new SQLException("Missing ID check result");
                    invalid += rows.getLong(1);
                }
            }
            long violations = 0;
            try (var rows = sql.executeQuery("PRAGMA main.foreign_key_check")) {
                while (rows.next()) violations++;
            }
            return new Report(TABLES.size(), invalid, violations);
        }
    }
}
