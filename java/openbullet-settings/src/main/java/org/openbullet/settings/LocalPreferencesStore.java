package org.openbullet.settings;

import com.google.gson.JsonObject;
import org.openbullet.settings.SettingsMigration.LocalPreferences;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Set;

/** Partial edits of the three local UI fields in a trusted, application-owned directory. */
public final class LocalPreferencesStore {
    private static final Set<String> FIELDS = Set.of("Culture", "WarnConfigNotSaved", "WarnDangerousConfig");
    private final Path document;
    private final Path backup;

    public LocalPreferencesStore(Path directory) {
        document = SettingsFiles.document(directory);
        backup = document.resolveSibling("LocalPreferences.bak.json");
    }

    private JsonObject current() throws IOException {
        try {
            return CustomizationSettings.object(SettingsFiles.readText(document));
        } catch (NoSuchFileException missing) {
            return new JsonObject();
        }
    }

    public LocalPreferences load() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            return SettingsMigration.readPreferences(SettingsMigration.generalSection(current()));
        }
    }

    /** Accept only exact Core keys. Missing fields are left untouched. */
    public LocalPreferences update(String patch) throws IOException {
        synchronized (SettingsFiles.LOCK) {
            var changes = CustomizationSettings.object(patch);
            if (!FIELDS.containsAll(changes.keySet())) throw new IllegalArgumentException("Unknown preference");
            return apply(changes, false);
        }
    }

    /** Restore the last three preferences without consuming the backup or reverting other fields. */
    public LocalPreferences restore() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            var saved = CustomizationSettings.object(SettingsFiles.readText(backup));
            if (!saved.keySet().equals(FIELDS)) throw new IllegalArgumentException("Invalid preference backup");
            return apply(saved, true);
        }
    }

    private LocalPreferences apply(JsonObject changes, boolean restoring) throws IOException {
        var root = current();
        var general = SettingsMigration.generalSection(root);
        // Resolve defaults on copies so an edit never expands untouched fields on disk.
        var before = SettingsMigration.readPreferences(general.deepCopy());
        changes.entrySet().forEach(entry -> general.add(entry.getKey(), entry.getValue()));
        var after = SettingsMigration.readPreferences(general.deepCopy());
        if (before.equals(after)) return before;

        if (restoring) {
            try (var next = new SettingsFiles.PendingFile(document, root.toString())) {
                next.commit();
            }
        } else {
            var previous = new JsonObject();
            previous.addProperty("Culture", before.culture());
            previous.addProperty("WarnConfigNotSaved", before.warnConfigNotSaved());
            previous.addProperty("WarnDangerousConfig", before.warnDangerousConfig());
            SettingsFiles.commitWithBackup(document, root.toString(), backup, previous.toString());
        }
        return after;
    }
}
