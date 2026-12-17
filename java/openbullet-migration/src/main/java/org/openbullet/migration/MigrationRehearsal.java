package org.openbullet.migration;

import org.openbullet.database.DatabaseBackup;
import org.openbullet.database.DatabaseMigration;
import org.openbullet.settings.SettingsBackup;
import org.openbullet.settings.SettingsMigration;
import org.openbullet.settings.ThemeBackup;
import org.openbullet.settings.ThemeStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Offline check of the Core files. Keep all inputs closed and the work directory private. */
public final class MigrationRehearsal {
    private MigrationRehearsal() {}

    /** Includes EF history, excludes SQLite internal tables. */
    public record Report(int tableCount, long rowCount) {}

    public record ThemeReport(Report database, int themeCount, ThemeStore.Selection selection) {}

    public static Report run(Path settings, Path database, Path trustedReference, Path privateWorkDirectory)
            throws IOException, SQLException {
        try (var work = Workspace.create(privateWorkDirectory)) {
            checkSettings(settings, work.directory());
            return checkDatabase(database, trustedReference, work.directory());
        }
    }

    /** Rehearse a separate Themes directory alongside the local settings and database. */
    public static ThemeReport runWithThemes(Path settings, Path database, Path trustedReference,
                                            Path themes, Path privateWorkDirectory) throws IOException, SQLException {
        var source = new ThemeStore(themes);
        try (var work = Workspace.create(privateWorkDirectory)) {
            String selected = checkSettings(settings, work.directory());
            var copy = source.copyTo(work.directory().resolve("Themes"));
            var names = copy.names();
            if (!names.equals(source.names()) || !copy.webJson().equals(source.webJson())) {
                throw new IOException("Theme list changed during transfer");
            }
            var selection = copy.selection(selected);
            var report = checkDatabase(database, trustedReference, work.directory());
            return new ThemeReport(report, names.size(), selection);
        }
    }

    /** Independent full settings (OBS), SQLite (OBD) and CSS (OBT) archives. */
    public record EncryptedBackups(Path settings, Path database, Path themes) {}

    /**
     * Restore into disposable storage, then rehearse the same transfer as runWithThemes.
     * The caller supplies a consistent set of archives and retains ownership of all passphrases.
     */
    public static ThemeReport runEncrypted(EncryptedBackups backups, Path trustedReference,
                                           Path privateWorkDirectory, char[] settingsPassword,
                                           char[] databasePassword, char[] themesPassword)
            throws IOException, GeneralSecurityException, SQLException {
        if (!Files.isRegularFile(backups.settings(), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected a regular settings backup");
        }
        var expected = DatabaseBackup.inspectSchema(trustedReference);
        DatabaseMigration.forCurrentCore(expected);

        try (var work = Workspace.create(privateWorkDirectory)) {
            var directory = work.directory();
            var settings = directory.resolve("OpenBulletSettings.json");
            var database = directory.resolve("OpenBullet.db");
            var themes = directory.resolve("Themes");

            // SettingsBackup restores beside its snapshot. Never run it in the source directory.
            Files.copy(backups.settings(), directory.resolve("OpenBulletSettings.json.enc"), LinkOption.NOFOLLOW_LINKS);
            new SettingsBackup(directory).restore(settingsPassword);
            DatabaseBackup.restoreEncrypted(backups.database(), databasePassword, database, expected);
            int restored = ThemeBackup.restore(backups.themes(), themesPassword, themes);

            var report = runWithThemes(settings, database, trustedReference, themes, directory);
            if (report.themeCount() != restored) throw new IOException("Restored theme count changed");
            return report;
        }
    }

    private static Report checkDatabase(Path database, Path trustedReference, Path directory)
            throws IOException, SQLException {
        if (Files.isSameFile(database, trustedReference)) {
            throw new IOException("An independent reference database is required");
        }
        var expected = DatabaseBackup.inspectSchema(trustedReference);
        var transfer = DatabaseMigration.forCurrentCore(expected);

        if (!expected.equals(DatabaseBackup.inspectSchema(database))) {
            throw new SQLException("Source schema differs from reference");
        }
        var before = counts(database);
        var snapshot = directory.resolve("snapshot.db");
        String digest = transfer.migrate(database, snapshot);
        DatabaseBackup.verify(snapshot, digest);
        if (!before.equals(counts(snapshot))) {
            throw new SQLException("Table row counts changed during transfer");
        }
        return new Report(before.size(), before.values().stream().reduce(0L, Math::addExact));
    }

    private static String checkSettings(Path settings, Path directory) throws IOException {
        if (!Files.isRegularFile(settings, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected a regular settings file");
        }
        var document = SettingsMigration.prepare(Files.readString(settings));
        var first = directory.resolve("first.json");
        var second = directory.resolve("second.json");
        document.publish(first);
        var imported = SettingsMigration.prepare(Files.readString(first));
        imported.publish(second);
        if (Files.mismatch(first, second) != -1
                || !document.localPreferences().equals(imported.localPreferences())
                || !document.customizationWebJson().equals(imported.customizationWebJson())
                || !document.limitedWebJson().equals(imported.limitedWebJson())) {
            throw new IOException("Settings changed on reimport");
        }
        return imported.theme();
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
        static Workspace create(Path parent) throws IOException {
            return new Workspace(Files.createTempDirectory(parent, ".rehearsal-"));
        }

        @Override public void close() throws IOException {
            // Files.walk does not follow symbolic links. Close directory handles before deleting.
            List<Path> paths;
            try (var files = Files.walk(directory)) {
                paths = files.toList();
            }
            IOException failure = null;
            for (var path : paths.reversed()) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException error) {
                    if (failure == null) failure = error;
                    else failure.addSuppressed(error);
                }
            }
            if (failure != null) throw failure;
        }
    }
}
