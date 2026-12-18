package org.openbullet.settings;

import com.google.gson.Gson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.settings.ThemeStore.Selection.*;

class UiSettingsReaderTest {
    @TempDir Path root;
    private UiSettingsReader reader;
    private Path document;
    private Path themes;

    @BeforeEach void setup() {
        var directories = new UserDataDirectoryProvider(root, new UserDataSettingsOptions("Dane Łódź"));
        document = directories.getPath("OpenBulletSettings.json");
        themes = directories.getPath("Themes");
        reader = new UiSettingsReader(directories);
    }

    private UiSettings load(String json) throws IOException {
        Files.createDirectories(document.getParent());
        Files.writeString(document, json);
        return reader.load();
    }

    @Test void defaultsDoNotCreateAnyFiles() throws Exception {
        var ui = reader.load();
        assertEquals("en", ui.preferences().culture());
        assertEquals("Default", ui.theme());
        assertEquals(100, ui.desktop().backgroundOpacity());
        assertEquals(18, ui.desktop().colors().size());
        assertEquals(MISSING, reader.themeSelection(ui));
        assertFalse(Files.exists(document.getParent()));
    }

    @Test void desktopFieldsStayLocalAndSnapshotsRemainImmutable() throws Exception {
        var ui = load("""
                {"GeneralSettings":{"Culture":"private-locale"},
                 "CustomizationSettings":{"Theme":"Łąka","WordWrap":true,"PlaySoundOnHit":true,
                  "MonacoTheme":"hc-black","BackgroundMain":"#123","BackgroundImagePath":"private-path",
                  "BackgroundOpacity":42.5,"Unknown":"private-extra"},
                 "SecuritySettings":{"AdminApiKey":"private-key"}}
                """);
        var desktop = ui.desktop();
        assertEquals("private-locale", ui.preferences().culture());
        assertEquals("private-path", desktop.backgroundImagePath());
        assertEquals(42.5, desktop.backgroundOpacity());
        assertEquals("#123", desktop.colors().get("BackgroundMain"));
        assertFalse(desktop.colors().containsKey("Unknown"));
        assertThrows(UnsupportedOperationException.class, () -> desktop.colors().clear());
        assertEquals("hc-black", desktop.monacoTheme());
        assertTrue(desktop.wordWrap() && desktop.playSoundOnHit());
        for (String view : List.of(ui.toString(), desktop.toString(), ui.limitedWebJson(),
                ui.customizationWebJson(), new Gson().toJson(ui))) {
            assertFalse(view.contains("private-"));
        }
        assertEquals("Default", load("{\"GeneralSettings\":{}}").theme());
        assertEquals("Łąka", ui.theme());
    }

    @Test void resolvesOnlyTheRequestedSnapshotWithoutReloadingJson() throws Exception {
        var ui = load("{\"CustomizationSettings\":{\"Theme\":\"Łąka\"}}");
        Files.createDirectory(themes);
        assertEquals(MISSING, reader.themeSelection(ui));
        Files.writeString(themes.resolve("Łąka.css"), "body {}");
        var other = load("{\"CustomizationSettings\":{\"Theme\":\"łąka\"}}");
        assertEquals(CASE_MISMATCH, reader.themeSelection(other));
        assertEquals(UNSET, reader.themeSelection(load("{\"CustomizationSettings\":{\"Theme\":\"\"}}")));
        Files.writeString(document, "{");
        assertThrows(IllegalArgumentException.class, reader::load);
        assertEquals(PRESENT, reader.themeSelection(ui));
    }

    @Test void invalidNamesAreNotReportedAsMissing() throws Exception {
        var ui = load("{\"CustomizationSettings\":{\"Theme\":\"../invalid\"}}");
        assertThrows(IllegalArgumentException.class, () -> reader.themeSelection(ui));
    }

    @Test void invalidThemeDirectoryDoesNotPreventReadingPreferences() throws Exception {
        Files.createDirectories(themes.getParent());
        Files.writeString(themes, "not a directory");
        var ui = reader.load();
        assertThrows(IOException.class, () -> reader.themeSelection(ui));
        assertEquals("en", ui.preferences().culture());
    }
}
