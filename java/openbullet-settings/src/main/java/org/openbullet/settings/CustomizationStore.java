package org.openbullet.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import org.openbullet.settings.SettingsFiles.PendingFile;

/** Local UTF-8 appearance preferences in a trusted, application-owned directory. */
public final class CustomizationStore {
    private final Path document;
    private final Path backup;

    public CustomizationStore(Path directory) {
        document = SettingsFiles.document(directory);
        backup = document.resolveSibling("CustomizationSettings.web.bak.json");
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
            String current = currentDocument();
            var before = CustomizationSettings.fromDocument(current);
            String edited = CustomizationSettings.updateDocument(current, webPatch);
            var after = CustomizationSettings.fromDocument(edited);
            if (before.webJson().equals(after.webJson())) return before;

            Files.createDirectories(document.getParent());
            // Prepare both files before replacing either. Each move is individually atomic.
            try (var next = new PendingFile(document, edited);
                 var previous = new PendingFile(backup, before.webJson())) {
                previous.commit();
                next.commit();
            }
            return after;
        }
    }

    /** Reapply the last backup without rolling back desktop fields or consuming the backup. */
    public CustomizationSettings restore() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            String current = currentDocument();
            var before = CustomizationSettings.fromDocument(current);
            String restored = CustomizationSettings.restoreDocument(current, SettingsFiles.readText(backup));
            var after = CustomizationSettings.fromDocument(restored);
            if (!before.webJson().equals(after.webJson())) {
                try (var next = new PendingFile(document, restored)) {
                    next.commit();
                }
            }
            return after;
        }
    }

    private String currentDocument() throws IOException {
        try {
            return SettingsFiles.readText(document);
        } catch (NoSuchFileException missing) {
            return "{}";
        }
    }
}
