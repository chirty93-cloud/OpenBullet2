package org.openbullet.settings;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class SettingsAppearanceTest {
    private static final String APPEARANCE = "{\"theme\":\"Łąka\",\"wordWrap\":true}";
    private static final String LANGUAGE = "{\"Culture\":\"pl\"}";
    private static final byte[] CSS = "body { color: green; }".getBytes(StandardCharsets.UTF_8);
    @TempDir Path work;
    private OpenBulletSettingsService service;
    private Path root;
    private Path themes;

    @BeforeEach void setup() {
        var paths = new UserDataDirectoryProvider(work, new UserDataSettingsOptions("Dane Łódź"));
        root = paths.rootPath();
        themes = paths.getPath("Themes");
        service = new OpenBulletSettingsService(paths);
    }

    @Test void themeDirectoryIsOptionalAndOpenedOnDemand() throws IOException {
        assertThrows(IOException.class, service::themes);
        assertFalse(Files.exists(root));
        service.updateAppearance(APPEARANCE);
        assertEquals("Łąka", service.load().theme());
        assertFalse(Files.exists(themes));
        assertThrows(IOException.class, service::selectedThemeCss);
        Files.createDirectory(themes);
        assertEquals(ThemeStore.Selection.MISSING, service.themeSelection());
        assertArrayEquals(new byte[0], service.selectedThemeCss());
    }

    @Test void readsConfiguredStylesheetAndTracksReplacements() throws IOException {
        Files.createDirectories(themes);
        service.themes().save("Łąka", CSS);
        assertEquals("[{\"name\":\"Łąka\"}]", service.themes().webJson());
        assertArrayEquals(CSS, Files.readAllBytes(themes.resolve("Łąka.css")));
        var appearance = service.updateAppearance(APPEARANCE);
        assertEquals(appearance.webJson(), service.load().customizationWebJson());
        assertEquals(ThemeStore.Selection.PRESENT, service.themeSelection());
        assertArrayEquals(CSS, service.selectedThemeCss());
        service.themes().save("Łąka", new byte[]{42});
        assertArrayEquals(new byte[]{42}, service.selectedThemeCss());
        service.restoreAppearance();
        assertEquals(ThemeStore.Selection.MISSING, service.themeSelection());
        assertArrayEquals(new byte[0], service.selectedThemeCss());
        assertArrayEquals(new byte[]{42}, service.themes().read("Łąka"));
    }

    @Test void distinguishesCaseMismatchAndUnsetWithoutChangingSelection() throws IOException {
        Files.createDirectories(themes);
        service.themes().save("default", CSS);
        assertEquals(ThemeStore.Selection.CASE_MISMATCH, service.themeSelection());
        assertEquals("Default", service.load().theme());
        service.updateAppearance("{\"theme\":\"\"}");
        assertEquals(ThemeStore.Selection.UNSET, service.themeSelection());
        assertArrayEquals(new byte[0], service.selectedThemeCss());
    }

    @Test void refusesUnsafeConfiguredNamesAtFileAccess() throws IOException {
        Files.createDirectories(themes);
        Files.writeString(root.resolve("OpenBulletSettings.json"),
                "{\"CustomizationSettings\":{\"Theme\":\"../outside\"}}");
        assertThrows(IllegalArgumentException.class, service::selectedThemeCss);
        assertThrows(IllegalArgumentException.class, service::themeSelection);
    }

    @Test void invalidGeneralSettingsBlockAppearanceEditsAndRestores() throws IOException {
        service.updateAppearance(APPEARANCE);
        var backup = root.resolve("CustomizationSettings.web.bak.json");
        var saved = Files.readAllBytes(backup);
        var document = root.resolve("OpenBulletSettings.json");
        String invalid = "{\"GeneralSettings\":{\"Culture\":false}}";
        Files.writeString(document, invalid);
        assertThrows(IllegalArgumentException.class, () -> service.updateAppearance(APPEARANCE));
        assertThrows(IllegalArgumentException.class, service::restoreAppearance);
        assertEquals(invalid, Files.readString(document));
        assertArrayEquals(saved, Files.readAllBytes(backup));
    }

    @Test void encryptedAppearanceRollbackKeepsLaterPreferences() throws Exception {
        var password = "test-only".toCharArray();
        service.updateAppearanceEncrypted(APPEARANCE, password);
        service.updatePreferences(LANGUAGE);
        service.verifyAppearanceEncrypted(password);
        assertThrows(GeneralSecurityException.class,
                () -> service.restoreAppearanceEncrypted("wrong".toCharArray()));
        assertEquals("Łąka", service.load().theme());
        assertEquals("Default", service.restoreAppearanceEncrypted(password).theme());
        assertEquals("pl", service.load().localPreferences().culture());
        assertFalse(Files.exists(root.resolve("CustomizationSettings.web.bak.json")));
    }

    @Test void concurrentUpdatesHaveIndependentRollbackFiles() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> service.updateAppearance(APPEARANCE));
            var b = pool.submit(() -> service.updatePreferences(LANGUAGE));
            a.get();
            b.get();
        }
        var result = service.load();
        assertEquals("Łąka", result.theme());
        assertEquals("pl", result.localPreferences().culture());
        service.restorePreferences();
        assertEquals("Łąka", service.load().theme());
        service.restoreAppearance();
        assertEquals("Default", service.load().theme());
        assertEquals("en", service.load().localPreferences().culture());
    }
}
