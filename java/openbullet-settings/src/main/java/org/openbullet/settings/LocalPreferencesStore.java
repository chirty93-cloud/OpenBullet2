package org.openbullet.settings;

import com.google.gson.JsonObject;
import org.openbullet.settings.SettingsMigration.LocalPreferences;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Set;
import java.util.function.Consumer;

/** Partial edits of the local UI fields in a trusted, application-owned directory. */
public final class LocalPreferencesStore {
    private static final Set<String> LEGACY_FIELDS = Set.of("Culture", "WarnConfigNotSaved", "WarnDangerousConfig");
    private static final Set<String> FIELDS = Set.of("Culture", "WarnConfigNotSaved", "WarnDangerousConfig",
            "UpdateChannel");
    private final Consumer<String> validateDocument;
    private final Path document;
    private final Path backup;
    private final EncryptedRollback<JsonObject> encrypted;

    public LocalPreferencesStore(Path directory) {
        this(directory, ignored -> {});
    }

    // The service validates the full UI model on the exact bytes used for each edit.
    LocalPreferencesStore(Path directory, Consumer<String> validateDocument) {
        this.validateDocument = validateDocument;
        document = SettingsFiles.document(directory);
        backup = document.resolveSibling("LocalPreferences.bak.json");
        encrypted = new EncryptedRollback<>(document.resolveSibling("LocalPreferences.bak.json.enc"),
                SettingsCipher.PREFERENCES, LocalPreferencesStore::snapshot);
    }

    private JsonObject current() throws IOException {
        try {
            String json = SettingsFiles.readText(document);
            validateDocument.accept(json);
            return CustomizationSettings.object(json);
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
        return update(patch, SettingsFiles::commitWithBackup);
    }

    LocalPreferences update(String patch, SettingsFiles.Backup writer) throws IOException {
        synchronized (SettingsFiles.LOCK) {
            var edit = preparePatch(patch);
            if (edit.changed()) writer.commit(document, edit.document(), backup, edit.previous());
            return edit.after();
        }
    }

    /** Authenticate any existing encrypted snapshot before replacing it. The caller owns the passphrase. */
    public LocalPreferences updateEncrypted(String patch, char[] passphrase)
            throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            var edit = preparePatch(patch);
            if (!edit.changed()) return edit.after();
            encrypted.commit(document, edit.document(), edit.previous(), passphrase);
            return edit.after();
        }
    }

    /** Restore the saved preferences without consuming the backup or reverting other fields. */
    public LocalPreferences restore() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            return restoreSnapshot(snapshot(SettingsFiles.readText(backup)));
        }
    }

    /** Authenticate and validate the encrypted snapshot without touching the document. */
    public void verifyEncrypted(char[] passphrase) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            encrypted.read(passphrase);
        }
    }

    public LocalPreferences restoreEncrypted(char[] passphrase) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            return restoreSnapshot(encrypted.read(passphrase));
        }
    }

    private static JsonObject snapshot(String json) {
        var saved = CustomizationSettings.object(json);
        if (!saved.keySet().equals(FIELDS) && !saved.keySet().equals(LEGACY_FIELDS)) {
            throw new IllegalArgumentException("Invalid preference backup");
        }
        // Supplying defaults must not add UpdateChannel to a legacy restore.
        SettingsMigration.readPreferences(saved.deepCopy());
        return saved;
    }

    void createBackup() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            var edit = prepare(new JsonObject());
            java.nio.file.Files.createDirectories(backup.getParent());
            try (var next = new SettingsFiles.PendingFile(backup, edit.previous())) {
                next.commit();
            }
        }
    }

    LocalPreferences savedPreferences() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            var fields = snapshot(SettingsFiles.readText(backup));
            if (!fields.has("UpdateChannel")) fields.addProperty("UpdateChannel", load().updateChannelCode());
            return SettingsMigration.readPreferences(fields);
        }
    }

    private LocalPreferences restoreSnapshot(JsonObject saved) throws IOException {
        var edit = prepare(saved);
        if (edit.changed()) {
            try (var next = new SettingsFiles.PendingFile(document, edit.document())) {
                next.commit();
            }
        }
        return edit.after();
    }

    private Edit preparePatch(String patch) throws IOException {
        var changes = CustomizationSettings.object(patch);
        var edit = prepare(changes);
        if (changes.has("UpdateChannel") && edit.after().updateChannel() == UpdateChannel.UNKNOWN) {
            throw new IllegalArgumentException("Unknown UpdateChannel");
        }
        return edit;
    }

    private Edit prepare(JsonObject changes) throws IOException {
        if (!FIELDS.containsAll(changes.keySet())) throw new IllegalArgumentException("Unknown preference");
        var root = current();
        var general = SettingsMigration.generalSection(root);
        // Resolve defaults on copies so an edit never expands untouched fields on disk.
        var before = SettingsMigration.readPreferences(general.deepCopy());
        changes.entrySet().forEach(entry -> general.add(entry.getKey(), entry.getValue()));
        var after = SettingsMigration.readPreferences(general.deepCopy());
        return new Edit(root, before, after);
    }

    private record Edit(JsonObject root, LocalPreferences before, LocalPreferences after) {
        boolean changed() {
            return !before.equals(after);
        }

        String document() {
            return root.toString();
        }

        String previous() {
            var previous = new JsonObject();
            previous.addProperty("Culture", before.culture());
            previous.addProperty("WarnConfigNotSaved", before.warnConfigNotSaved());
            previous.addProperty("WarnDangerousConfig", before.warnDangerousConfig());
            previous.addProperty("UpdateChannel", before.updateChannelCode());
            return previous.toString();
        }
    }
}
