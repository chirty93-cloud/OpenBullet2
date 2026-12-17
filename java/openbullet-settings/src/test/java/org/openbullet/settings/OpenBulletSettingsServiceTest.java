package org.openbullet.settings;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class OpenBulletSettingsServiceTest {
    @TempDir Path work;
    private OpenBulletSettingsService service;
    private UserDataDirectoryProvider paths;
    private Path document;
    private static final String PATCH = "{\"Culture\":\"pl\",\"UpdateChannel\":1}";

    @BeforeEach void setup() {
        paths = new UserDataDirectoryProvider(work, new UserDataSettingsOptions("Dane Łódź"));
        document = paths.getPath("OpenBulletSettings.json");
        service = new OpenBulletSettingsService(paths);
    }

    @Test void missingDocumentAndNoOpUseDefaultsWithoutCreatingAnything() throws IOException {
        var defaults = service.load();
        assertEquals("Default", defaults.theme());
        assertEquals(UpdateChannel.RELEASE, defaults.localPreferences().updateChannel());
        assertEquals(defaults.localPreferences(), service.updatePreferences("{\"Culture\":\"en\"}"));
        assertFalse(Files.exists(paths.rootPath()));
    }

    @Test void firstChangeAndRollbackStayInsideSelectedDirectory() throws IOException {
        var other = new OpenBulletSettingsService(new UserDataDirectoryProvider(work, new UserDataSettingsOptions()));
        var before = service.load();
        var changed = service.updatePreferences(PATCH);
        assertEquals(UpdateChannel.STAGING, changed.updateChannel());
        assertEquals(changed, service.load().localPreferences());
        assertEquals(before.localPreferences(), other.load().localPreferences());
        assertTrue(Files.exists(document));
        assertTrue(Files.exists(paths.getPath("LocalPreferences.bak.json")));
        assertFalse(Files.exists(work.resolve("UserData")));
        assertEquals(before.localPreferences(), service.restorePreferences());
        assertEquals(before.localPreferences(), service.load().localPreferences());
    }

    @Test void reloadsExternalEditsAndKeepsLocalDataOutOfBothViews() throws IOException {
        Files.createDirectories(paths.rootPath());
        Files.writeString(document, """
                {"CustomizationSettings":{"Theme":"Łąka"},"Other":"private-value"}
                """);
        var first = service.load();
        assertEquals("Łąka", first.theme());
        new LocalPreferencesStore(paths.rootPath()).update(PATCH);
        var second = service.load();
        assertEquals("en", first.localPreferences().culture());
        assertEquals("pl", second.localPreferences().culture());
        assertEquals(first.limitedWebJson(), second.limitedWebJson());
        assertEquals(first.customizationWebJson(), second.customizationWebJson());
        assertFalse(second.limitedWebJson().contains("private-value"));
        assertFalse(second.customizationWebJson().contains("private-value"));
        service.updatePreferences("{\"WarnConfigNotSaved\":false}");
        assertEquals("private-value", JsonParser.parseString(Files.readString(document))
                .getAsJsonObject().get("Other").getAsString());
        assertEquals("Łąka", service.load().theme());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "{}", "{\"CustomizationSettings\":{\"WordWrap\":42}}",
            "{\"GeneralSettings\":{\"ConfigSectionOnLoad\":-1}}"})
    void invalidDocumentBlocksChangesAndRollback(String invalid) throws IOException {
        service.updatePreferences(PATCH);
        Path backup = paths.getPath("LocalPreferences.bak.json");
        var saved = Files.readAllBytes(backup);
        Files.writeString(document, invalid);
        assertThrows(IllegalArgumentException.class, service::load);
        assertThrows(IllegalArgumentException.class, () -> service.updatePreferences(PATCH));
        assertThrows(IllegalArgumentException.class, service::restorePreferences);
        assertEquals(invalid, Files.readString(document));
        assertArrayEquals(saved, Files.readAllBytes(backup));
    }

    @Test void encryptedRollbackWorksAfterDocumentLoss() throws Exception {
        var password = "test-only".toCharArray();
        var before = service.updatePreferences(PATCH);
        service.updatePreferencesEncrypted("{\"UpdateChannel\":2}", password);
        service.verifyPreferencesEncrypted(password);
        assertThrows(GeneralSecurityException.class, () -> service.restorePreferencesEncrypted("wrong".toCharArray()));
        assertEquals(UpdateChannel.DISABLED, service.load().localPreferences().updateChannel());
        Files.delete(document);
        assertEquals(before, service.restorePreferencesEncrypted(password));
        assertEquals(before, service.load().localPreferences());
    }

    @Test void concurrentServicesPreserveDisjointChanges() throws Exception {
        var second = new OpenBulletSettingsService(paths);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> service.updatePreferences(PATCH));
            var b = pool.submit(() -> second.updatePreferences("{\"WarnConfigNotSaved\":false}"));
            a.get();
            b.get();
        }
        var result = service.load().localPreferences();
        assertEquals("pl", result.culture());
        assertFalse(result.warnConfigNotSaved());
        assertEquals(UpdateChannel.STAGING, result.updateChannel());
    }
}
