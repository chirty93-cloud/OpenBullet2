package org.openbullet.settings;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.function.Consumer;

import org.openbullet.settings.SettingsFiles.PendingFile;

/** Local UTF-8 appearance preferences in a trusted, application-owned directory. */
public final class CustomizationStore {
    private final Consumer<String> validateDocument;
    private final Path document;
    private final Path backup;
    private final EncryptedRollback<String> encrypted;

    public CustomizationStore(Path directory) {
        this(directory, ignored -> {});
    }

    CustomizationStore(Path directory, Consumer<String> validateDocument) {
        this.validateDocument = validateDocument;
        document = SettingsFiles.document(directory);
        backup = document.resolveSibling("CustomizationSettings.web.bak.json");
        encrypted = new EncryptedRollback<>(document.resolveSibling("CustomizationSettings.web.bak.json.enc"),
                SettingsCipher.APPEARANCE, json -> {
                    CustomizationSettings.restoreDocument("{}", json);
                    return json;
                });
    }

    /** Missing files yield defaults without creating a directory or a document. */
    public CustomizationSettings load() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            return CustomizationSettings.fromDocument(currentDocument());
        }
    }

    /** Save the previous four web fields before committing an actual change. */
    public CustomizationSettings update(String webPatch) throws IOException {
        synchronized (SettingsFiles.LOCK) {
            var edit = prepare(webPatch);
            if (edit.changed()) SettingsFiles.commitWithBackup(document, edit.document(), backup, edit.previous());
            return edit.after();
        }
    }

    /** Back up only the four previous Web appearance fields. The caller owns the passphrase. */
    public CustomizationSettings updateEncrypted(String webPatch, char[] passphrase)
            throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            var edit = prepare(webPatch);
            if (edit.changed()) encrypted.commit(document, edit.document(), edit.previous(), passphrase);
            return edit.after();
        }
    }

    private record Edit(String document, String previous, CustomizationSettings after) {
        boolean changed() {
            return !previous.equals(after.webJson());
        }
    }

    private Edit prepare(String webPatch) throws IOException {
        String current = currentDocument();
        String previous = CustomizationSettings.fromDocument(current).webJson();
        String edited = CustomizationSettings.updateDocument(current, webPatch);
        return new Edit(edited, previous, CustomizationSettings.fromDocument(edited));
    }

    /** Reapply the last backup without rolling back desktop fields or consuming the backup. */
    public CustomizationSettings restore() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            return restoreSnapshot(SettingsFiles.readText(backup));
        }
    }

    public void verifyEncrypted(char[] passphrase) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            encrypted.read(passphrase);
        }
    }

    public CustomizationSettings restoreEncrypted(char[] passphrase) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            return restoreSnapshot(encrypted.read(passphrase));
        }
    }

    private CustomizationSettings restoreSnapshot(String snapshot) throws IOException {
        String current = currentDocument();
        var before = CustomizationSettings.fromDocument(current);
        String restored = CustomizationSettings.restoreDocument(current, snapshot);
        var after = CustomizationSettings.fromDocument(restored);
        if (!before.webJson().equals(after.webJson())) {
            try (var next = new PendingFile(document, restored)) {
                next.commit();
            }
        }
        return after;
    }

    private Path desktopBackup() {
        return document.resolveSibling("CustomizationSettings.desktop.bak.json");
    }

    private static com.google.gson.JsonObject snapshot(UiSettings.DesktopAppearance settings) {
        var result = new com.google.gson.JsonObject();
        settings.colors().forEach(result::addProperty);
        result.addProperty("Theme", settings.theme());
        result.addProperty("WordWrap", settings.wordWrap());
        return result;
    }

    void updateDesktop(UiSettings.DesktopAppearance expected, String theme, boolean wrap,
                       java.util.Map<String, String> colors, SettingsFiles.Backup writer) throws IOException {
        synchronized (SettingsFiles.LOCK) {
            var root = CustomizationSettings.object(currentDocument());
            var before = CustomizationSettings.fromDocument(root.toString()).desktop();
            if (!before.equals(expected)) throw new IOException("Appearance changed");
            if (!root.has("CustomizationSettings")) root.add("CustomizationSettings", new com.google.gson.JsonObject());
            var section = root.getAsJsonObject("CustomizationSettings");
            colors.forEach((field, value) -> {
                if (!before.colors().containsKey(field) || !value.matches("#[0-9a-fA-F]{8}")) {
                    throw new IllegalArgumentException("Invalid desktop color");
                }
                section.addProperty(field, value);
            });
            if (!before.theme().equals(theme)) section.addProperty("Theme", theme);
            if (before.wordWrap() != wrap) section.addProperty("WordWrap", wrap);
            var edited = root.toString();
            if (!before.equals(SettingsMigration.prepare(edited).uiSettings().desktop())) {
                writer.commit(document, edited, desktopBackup(), snapshot(before).toString());
            }
        }
    }

    UiSettings.DesktopAppearance savedDesktop() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            var fields = CustomizationSettings.object(SettingsFiles.readText(desktopBackup()));
            var root = new com.google.gson.JsonObject();
            root.add("CustomizationSettings", fields);
            var result = CustomizationSettings.fromDocument(root.toString()).desktop();
            if (!snapshot(result).equals(fields)) throw new IllegalArgumentException("Invalid desktop backup");
            return result;
        }
    }

    private String currentDocument() throws IOException {
        try {
            String json = SettingsFiles.readText(document);
            validateDocument.accept(json);
            return json;
        } catch (NoSuchFileException missing) {
            return "{}";
        }
    }
}
