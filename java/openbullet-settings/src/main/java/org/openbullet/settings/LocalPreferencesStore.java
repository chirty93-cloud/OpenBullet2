package org.openbullet.settings;

import com.google.gson.JsonObject;
import org.openbullet.settings.SettingsMigration.LocalPreferences;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Set;

/** Partial edits of the three local UI fields in a trusted, application-owned directory. */
public final class LocalPreferencesStore {
    private static final Set<String> FIELDS = Set.of("Culture", "WarnConfigNotSaved", "WarnDangerousConfig");
    private final Path document;
    private final Path backup;
    private final Path encrypted;

    public LocalPreferencesStore(Path directory) {
        document = SettingsFiles.document(directory);
        backup = document.resolveSibling("LocalPreferences.bak.json");
        encrypted = document.resolveSibling("LocalPreferences.bak.json.enc");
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
            var edit = prepare(CustomizationSettings.object(patch));
            if (edit.changed()) SettingsFiles.commitWithBackup(document, edit.document(), backup, edit.previous());
            return edit.after();
        }
    }

    /** Authenticate any existing encrypted snapshot before replacing it. The caller owns the passphrase. */
    public LocalPreferences updateEncrypted(String patch, char[] passphrase)
            throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            var edit = prepare(CustomizationSettings.object(patch));
            if (!edit.changed()) return edit.after();
            if (!Files.notExists(encrypted, LinkOption.NOFOLLOW_LINKS)) readEncrypted(passphrase);
            byte[] plaintext = edit.previous().getBytes(StandardCharsets.UTF_8);
            try {
                var bytes = SettingsCipher.PREFERENCES.encrypt(plaintext, passphrase);
                SettingsFiles.commitWithBackup(document, edit.document(), encrypted, ByteBuffer.wrap(bytes));
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
            return edit.after();
        }
    }

    /** Restore the last three preferences without consuming the backup or reverting other fields. */
    public LocalPreferences restore() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            return restoreSnapshot(snapshot(SettingsFiles.readText(backup)));
        }
    }

    /** Authenticate and validate the encrypted snapshot without touching the document. */
    public void verifyEncrypted(char[] passphrase) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            readEncrypted(passphrase);
        }
    }

    public LocalPreferences restoreEncrypted(char[] passphrase) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            return restoreSnapshot(readEncrypted(passphrase));
        }
    }

    private JsonObject readEncrypted(char[] passphrase) throws IOException, GeneralSecurityException {
        byte[] plaintext = SettingsCipher.PREFERENCES.decrypt(SettingsFiles.read(encrypted), passphrase);
        try {
            return snapshot(SettingsFiles.decode(plaintext));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private static JsonObject snapshot(String json) {
        var saved = CustomizationSettings.object(json);
        if (!saved.keySet().equals(FIELDS)) throw new IllegalArgumentException("Invalid preference backup");
        SettingsMigration.readPreferences(saved);
        return saved;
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
            return previous.toString();
        }
    }
}
