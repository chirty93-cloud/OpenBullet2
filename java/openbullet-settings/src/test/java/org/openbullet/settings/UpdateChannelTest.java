package org.openbullet.settings;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class UpdateChannelTest {
    @TempDir Path directory;

    @ParameterizedTest
    @CsvSource({"0, RELEASE", "1, STAGING", "2, DISABLED", "45, UNKNOWN", "-1, UNKNOWN"})
    void publishesNumericCoreValuesWithoutChangingWebViews(int code, UpdateChannel channel) throws IOException {
        var defaults = SettingsMigration.prepare("{\"GeneralSettings\":{}}");
        assertEquals(UpdateChannel.RELEASE, defaults.localPreferences().updateChannel());
        var plan = SettingsMigration.prepare("{\"GeneralSettings\":{\"UpdateChannel\":" + code + "}}");
        assertEquals(channel, plan.localPreferences().updateChannel());
        assertEquals(defaults.limitedWebJson(), plan.limitedWebJson());
        assertEquals(defaults.customizationWebJson(), plan.customizationWebJson());
        plan.publish(directory.resolve("OpenBulletSettings.json"));
        var store = new LocalPreferencesStore(directory);
        assertEquals(code, store.load().updateChannelCode());
        store.update("{\"Culture\":\"pl\"}");
        assertEquals(code, store.load().updateChannelCode());
        store.update("{\"UpdateChannel\":2}");
        assertEquals(UpdateChannel.DISABLED, store.load().updateChannel());
        assertEquals(code, store.restore().updateChannelCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "true", "\"Release\"", "0.5", "2147483648", "[]", "{}"})
    void rejectsMalformedInput(String value) {
        assertThrows(IllegalArgumentException.class,
                () -> SettingsMigration.prepare("{\"GeneralSettings\":{\"UpdateChannel\":" + value + "}}"));
    }

    @Test void rejectsUnsupportedEditsWithoutChangingFiles() throws IOException {
        var store = new LocalPreferencesStore(directory);
        store.update("{\"UpdateChannel\":0}");
        var document = directory.resolve("OpenBulletSettings.json");
        assertFalse(Files.exists(document));
        store.update("{\"UpdateChannel\":1}");
        var original = Files.readString(document);
        for (String edit : new String[]{"{\"UpdateChannel\":3}", "{\"updateChannel\":0}", "{\"UpdateChannel\":null}"}) {
            assertThrows(IllegalArgumentException.class, () -> store.update(edit));
            assertEquals(original, Files.readString(document));
        }
        assertEquals(UpdateChannel.RELEASE, store.restore().updateChannel());
    }

    @Test void legacySnapshotsLeaveTheCurrentChannelIntact() throws Exception {
        var store = new LocalPreferencesStore(directory);
        var password = "test-only".toCharArray();
        String legacy = """
                {"Culture":"pl","WarnConfigNotSaved":false,"WarnDangerousConfig":true}
                """;
        Files.writeString(directory.resolve("LocalPreferences.bak.json"), legacy);
        Files.write(directory.resolve("LocalPreferences.bak.json.enc"),
                SettingsCipher.PREFERENCES.encrypt(legacy.getBytes(StandardCharsets.UTF_8), password));
        var document = directory.resolve("OpenBulletSettings.json");
        Files.writeString(document, "{\"GeneralSettings\":{\"UpdateChannel\":2}}");
        var restored = store.restore();
        assertEquals("pl", restored.culture());
        assertEquals(UpdateChannel.DISABLED, restored.updateChannel());
        Files.writeString(document, "{\"GeneralSettings\":{\"UpdateChannel\":2}}");
        assertEquals(restored, store.restoreEncrypted(password));
        store.updateEncrypted("{\"UpdateChannel\":1}", password);
        assertEquals(UpdateChannel.STAGING, store.load().updateChannel());
        assertEquals(restored, store.restoreEncrypted(password));
    }
}
