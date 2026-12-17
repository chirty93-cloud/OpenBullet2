package org.openbullet.migration;

import org.openbullet.database.AdministrativeService;
import org.openbullet.database.DatabaseSchema;
import org.openbullet.database.SqliteDatabase;
import org.openbullet.settings.OpenBulletSettingsService;
import org.openbullet.settings.SettingsMigration.LocalPreferences;
import org.openbullet.settings.UserDataDirectoryProvider;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;

/** Read-only local application view. The host supplies trusted paths and an independent schema. */
public final class ApplicationService {
    private final OpenBulletSettingsService settings;
    private final AdministrativeService administration;

    private ApplicationService(UserDataDirectoryProvider directories, Path database, DatabaseSchema expected) {
        settings = new OpenBulletSettingsService(directories);
        administration = new AdministrativeService(new SqliteDatabase(database), expected);
    }

    public static ApplicationService forNative(UserDataDirectoryProvider directories, DatabaseSchema expected) {
        return new ApplicationService(directories, directories.nativeDatabase(), expected);
    }

    public static ApplicationService forWeb(UserDataDirectoryProvider directories, String defaultConnection,
                                            DatabaseSchema expected) {
        return new ApplicationService(directories, directories.webDatabase(defaultConnection), expected);
    }

    /** JSON and SQLite are separate reads. Quiesce writers when a common point in time is required. */
    public Snapshot load() throws IOException, SQLException {
        var current = settings.load();
        return new Snapshot(current.localPreferences(), current.theme(), current.limitedWebJson(),
                current.customizationWebJson(), administration.load());
    }

    /** For local use only. Send only the appropriate explicit JSON projection to a Web client. */
    public record Snapshot(LocalPreferences preferences, String theme, String limitedWebJson,
                           String customizationWebJson, AdministrativeService.Snapshot administration) {
        @Override public String toString() {
            return "ApplicationSnapshot[administration=" + administration + "]";
        }
    }
}
