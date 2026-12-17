package org.openbullet.migration;

import org.openbullet.database.DatabaseBackup;
import org.openbullet.database.DatabaseMigration;
import org.openbullet.settings.SettingsMigration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/** Offline check of the Core files. Keep all inputs closed and the work directory private. */
public final class MigrationRehearsal {
    private MigrationRehearsal() {}

    /** Includes EF history, excludes SQLite internal tables. */
    public record Report(int tableCount, long rowCount) {}

    public static Report run(Path settings, Path database, Path trustedReference, Path privateWorkDirectory)
            throws IOException, SQLException {
        if (!Files.isRegularFile(settings, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected a regular settings file");
        }
        if (Files.isSameFile(database, trustedReference)) {
            throw new IOException("An independent reference database is required");
        }
        var document = SettingsMigration.prepare(Files.readString(settings));
        var expected = DatabaseBackup.inspectSchema(trustedReference);
        var transfer = DatabaseMigration.forCurrentCore(expected);

        try (var work = new Workspace(Files.createTempDirectory(privateWorkDirectory, ".rehearsal-"))) {
            checkSettings(document, work.directory());
            if (!expected.equals(DatabaseBackup.inspectSchema(database))) {
                throw new SQLException("Source schema differs from reference");
            }
            var before = counts(database);
            var snapshot = work.directory().resolve("snapshot.db");
            String digest = transfer.migrate(database, snapshot);
            DatabaseBackup.verify(snapshot, digest);
            if (!before.equals(counts(snapshot))) {
                throw new SQLException("Table row counts changed during transfer");
            }
            return new Report(before.size(), before.values().stream().reduce(0L, Math::addExact));
        }
    }

    private static void checkSettings(SettingsMigration document, Path directory) throws IOException {
        var first = directory.resolve("first.json");
        var second = directory.resolve("second.json");
        document.publish(first);
        var imported = SettingsMigration.prepare(Files.readString(first));
        imported.publish(second);
        if (Files.mismatch(first, second) != -1
                || !document.customizationWebJson().equals(imported.customizationWebJson())
                || !document.limitedWebJson().equals(imported.limitedWebJson())) {
            throw new IOException("Settings changed on reimport");
        }
    }

    private static Map<String, Long> counts(Path file) throws SQLException {
        String url = "jdbc:sqlite:" + file.toAbsolutePath().toUri().toASCIIString() + "?mode=ro&immutable=1";
        try (var connection = DriverManager.getConnection(url); var sql = connection.createStatement()) {
            sql.execute("PRAGMA trusted_schema=OFF");
            var tables = new ArrayList<String>();
            try (var rows = sql.executeQuery("""
                    SELECT name FROM main.sqlite_schema WHERE type='table' AND name NOT GLOB 'sqlite_*'
                    """)) {
                while (rows.next()) tables.add(rows.getString(1));
            }
            var counts = new HashMap<String, Long>();
            for (String table : tables) {
                String quoted = "\"" + table.replace("\"", "\"\"") + "\"";
                try (var rows = sql.executeQuery("SELECT COUNT(*) FROM main." + quoted)) {
                    if (!rows.next()) throw new SQLException("Missing row count");
                    counts.put(table, rows.getLong(1));
                }
            }
            return counts;
        }
    }

    private record Workspace(Path directory) implements AutoCloseable {
        @Override public void close() throws IOException {
            try (var files = Files.list(directory)) {
                for (Path file : files.toList()) Files.delete(file);
            }
            Files.delete(directory);
        }
    }
}
