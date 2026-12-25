import org.openbullet.database.DatabaseBackup;
import org.openbullet.settings.OpenBulletSettingsService;
import org.openbullet.settings.UserDataDirectoryProvider;
import org.openbullet.settings.UserDataSettingsOptions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class CoreProbe {
    public static void main(String[] args) throws Exception {
        var paths = new UserDataDirectoryProvider(Path.of("."), new UserDataSettingsOptions("Dane Łódź"));
        var service = new OpenBulletSettingsService(paths);
        var password = "disposable-e2e-only".toCharArray();
        var archive = Path.of("snapshot.enc");
        switch (args[0]) {
            case "edit" -> {
                var before = service.load();
                if (!before.theme().equals("Łąka") || before.limitedWebJson().contains("private-marker")
                        || before.customizationWebJson().contains("private-marker"))
                    throw new AssertionError("Unexpected projection");
                service.updatePreferencesEncrypted("{\"Culture\":\"pl\",\"UpdateChannel\":1}", password);
                if (!service.load().localPreferences().culture().equals("pl"))
                    throw new AssertionError("Preferences were not persisted");
            }
            case "undo" -> {
                service.verifyPreferencesEncrypted(password);
                service.restorePreferencesEncrypted(password);
            }
            case "backup" -> {
                DatabaseBackup.saveEncrypted(paths.nativeDatabase(), archive, password);
                DatabaseBackup.verifyEncrypted(archive, password);
            }
            case "reject" -> {
                var destination = Path.of("rejected.db");
                try {
                    DatabaseBackup.restoreEncrypted(Path.of("damaged.enc"), password, destination);
                    throw new AssertionError("Damaged archive accepted");
                } catch (IOException expected) {
                    if (Files.exists(destination)) throw new AssertionError("Partial database published");
                }
            }
            case "restore" -> DatabaseBackup.restoreEncrypted(archive, password, paths.nativeDatabase());
            default -> throw new IllegalArgumentException("Unknown test phase");
        }
        System.out.println("java:" + args[0]);
    }
}
