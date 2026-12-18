package org.openbullet.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Read-only access for Web and Desktop. The directory is fixed, each load reads the current JSON. */
public final class UiSettingsReader {
    private final Path document;
    private final Path themes;

    public UiSettingsReader(UserDataDirectoryProvider directories) {
        document = SettingsFiles.document(directories.rootPath());
        themes = directories.getPath("Themes");
    }

    public UiSettings load() throws IOException {
        return loadDocument().uiSettings();
    }

    SettingsMigration loadDocument() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            try {
                return SettingsMigration.prepare(SettingsFiles.readText(document));
            } catch (NoSuchFileException missing) {
                return SettingsMigration.prepare("{\"GeneralSettings\":{}}");
            }
        }
    }

    /** Resolve the supplied snapshot's name without rereading settings or loading stylesheet bytes. */
    public ThemeStore.Selection themeSelection(UiSettings snapshot) throws IOException {
        String name = snapshot.theme();
        if (name.isBlank()) return ThemeStore.Selection.UNSET;
        ThemeStore.validate(name);
        if (Files.notExists(themes, NOFOLLOW_LINKS)) return ThemeStore.Selection.MISSING;
        return new ThemeStore(themes).selection(name);
    }
}
