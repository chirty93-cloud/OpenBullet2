package org.openbullet.migration;

import org.openbullet.database.AdministrativeService;
import org.openbullet.database.DatabaseSchema;
import org.openbullet.database.SqliteDatabase;
import org.openbullet.migration.ApplicationDiagnostics.Code;
import org.openbullet.migration.ApplicationDiagnostics.Level;
import org.openbullet.migration.ApplicationDiagnostics.Stage;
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

    private final ApplicationDiagnostics diagnostics;

    ApplicationService(UserDataDirectoryProvider directories, Path database, DatabaseSchema expected,
                       ApplicationDiagnostics diagnostics) {
        this.diagnostics = diagnostics;
        settings = new OpenBulletSettingsService(directories);
        administration = new AdministrativeService(new SqliteDatabase(database), expected);
    }

    public static ApplicationService forNative(UserDataDirectoryProvider directories, DatabaseSchema expected) {
        return new ApplicationService(directories, directories.nativeDatabase(), expected,
                new ApplicationDiagnostics(ApplicationBootstrap.Host.NATIVE, Level.INFORMATION, ApplicationDiagnostics::log));
    }

    public static ApplicationService forWeb(UserDataDirectoryProvider directories, String defaultConnection,
                                            DatabaseSchema expected) {
        return new ApplicationService(directories, directories.webDatabase(defaultConnection), expected,
                new ApplicationDiagnostics(ApplicationBootstrap.Host.WEB, Level.INFORMATION, ApplicationDiagnostics::log));
    }

    /** JSON and SQLite are separate reads. Quiesce writers when a common point in time is required. */
    public Snapshot load() throws IOException, SQLException {
        Stage stage = Stage.SETTINGS;
        try {
            var current = settings.load();
            diagnostics.emit(stage, Level.DEBUG, Code.SETTINGS_LOADED);
            stage = Stage.DATABASE;
            var admin = administration.load();
            if (admin.integrity().valid()) diagnostics.emit(stage, Level.DEBUG, Code.CHECKS_PASSED);
            else diagnostics.emit(stage, Level.WARNING, Code.INTEGRITY_VIOLATIONS);
            return new Snapshot(current.localPreferences(), current.theme(), current.limitedWebJson(),
                    current.customizationWebJson(), admin);
        } catch (IOException | SQLException | RuntimeException failure) {
            diagnostics.failed(stage, failure);
            throw failure;
        }
    }

    /** For local use only. Send only the appropriate explicit JSON projection to a Web client. */
    public record Snapshot(LocalPreferences preferences, String theme, String limitedWebJson,
                           String customizationWebJson, AdministrativeService.Snapshot administration) {
        @Override public String toString() {
            return "ApplicationSnapshot[administration=" + administration + "]";
        }
    }
}
