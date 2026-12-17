package org.openbullet.settings;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class EncryptedAppearanceTest {
    @TempDir Path directory;
    private static final String PATCH = """
            {"theme":"Noc","monacoTheme":"vs","wordWrap":true,"playSoundOnHit":true}
            """;
    private static final String NEXT = "{\"theme\":\"Dzień\"}";
    private final char[] password = "test-only-Łódź".toCharArray();
    private CustomizationStore store;
    private Path document, archive;

    @BeforeEach void setup() throws IOException {
        store = new CustomizationStore(directory);
        document = directory.resolve("OpenBulletSettings.json");
        archive = directory.resolve("CustomizationSettings.web.bak.json.enc");
        Files.writeString(document, """
                {"CustomizationSettings":{"Theme":"Łąka","BackgroundImagePath":"private.png"},
                 "Other":[null,42]}
                """);
    }

    @Test void onlyFourFieldsAreArchivedAndRestored() throws Exception {
        var before = store.load();
        store.updateEncrypted(PATCH, password);
        byte[] bytes = Files.readAllBytes(archive);
        assertArrayEquals(new byte[]{'O','B','A',1}, Arrays.copyOf(bytes, 4));
        var json = SettingsFiles.decode(SettingsCipher.APPEARANCE.decrypt(bytes, password));
        assertEquals(JsonParser.parseString("""
                {"theme":"Łąka","monacoTheme":"vs-dark","wordWrap":false,"playSoundOnHit":false}
                """), JsonParser.parseString(json));
        try (var files = Files.list(directory)) {
            assertEquals(Set.of(document, archive), Set.copyOf(files.toList()));
        }
        var preferences = new LocalPreferencesStore(directory);
        var later = preferences.update("{\"Culture\":\"pl\",\"WarnConfigNotSaved\":false}");
        Files.writeString(document, Files.readString(document).replace("private.png", "new.png"));
        var current = Files.readAllBytes(document);
        store.verifyEncrypted(password);
        assertArrayEquals(current, Files.readAllBytes(document));
        assertEquals(before.webJson(), store.restoreEncrypted(password).webJson());
        assertEquals(later, preferences.load());
        var root = JsonParser.parseString(Files.readString(document)).getAsJsonObject();
        assertEquals("new.png", root.getAsJsonObject("CustomizationSettings").get("BackgroundImagePath").getAsString());
        assertEquals(JsonParser.parseString("[null,42]"), root.get("Other"));
        assertArrayEquals(bytes, Files.readAllBytes(archive));
    }

    @Test void wrongPasswordCannotReplaceOrRestore() throws Exception {
        store.updateEncrypted(PATCH, password);
        var saved = Files.readAllBytes(archive);
        var current = Files.readAllBytes(document);
        char[] wrong = "other".toCharArray();
        assertThrows(GeneralSecurityException.class, () -> store.updateEncrypted(NEXT, wrong));
        assertThrows(GeneralSecurityException.class, () -> store.restoreEncrypted(wrong));
        assertArrayEquals(saved, Files.readAllBytes(archive));
        assertArrayEquals(current, Files.readAllBytes(document));
    }

    @Test void corruptedArchiveBlocksEditsAndNeverFallsBackToPlaintext() throws Exception {
        store.update(NEXT);
        store.updateEncrypted(PATCH, password);
        var damaged = Files.readAllBytes(archive);
        damaged[damaged.length - 1] ^= 1;
        Files.write(archive, damaged);
        assertThrows(GeneralSecurityException.class, () -> store.verifyEncrypted(password));
        assertThrows(GeneralSecurityException.class, () -> store.restoreEncrypted(password));
        assertThrows(GeneralSecurityException.class, () -> store.updateEncrypted(NEXT, password));
        assertEquals("Noc", store.load().theme());
        assertArrayEquals(damaged, Files.readAllBytes(archive));
        assertEquals("Łąka", store.restore().theme());
    }

    @Test void rejectsBothOtherArchiveTypes() throws Exception {
        var current = Files.readAllBytes(document);
        for (var type : new SettingsCipher[]{SettingsCipher.DOCUMENT, SettingsCipher.PREFERENCES}) {
            Files.write(archive, type.encrypt(store.load().webJson().getBytes(StandardCharsets.UTF_8), password));
            assertThrows(IOException.class, () -> store.verifyEncrypted(password));
            assertThrows(IOException.class, () -> store.restoreEncrypted(password));
        }
        assertArrayEquals(current, Files.readAllBytes(document));
    }

    @Test void validAuthenticationDoesNotExcuseMissingFields() throws Exception {
        Files.write(archive, SettingsCipher.APPEARANCE.encrypt(NEXT.getBytes(StandardCharsets.UTF_8), password));
        assertThrows(IllegalArgumentException.class, () -> store.verifyEncrypted(password));
        assertThrows(IllegalArgumentException.class, () -> store.updateEncrypted(PATCH, password));
        assertEquals("Łąka", store.load().theme());
    }

    @Test void repeatedEditKeepsSnapshotAndLaterChangeAdvancesIt() throws Exception {
        var previous = store.updateEncrypted(PATCH, password);
        var saved = Files.readAllBytes(archive);
        store.updateEncrypted(PATCH, password);
        assertArrayEquals(saved, Files.readAllBytes(archive));
        store.updateEncrypted(NEXT, password);
        Files.delete(document);
        assertEquals(previous.webJson(), store.restoreEncrypted(password).webJson());
        assertEquals(previous.webJson(), store.load().webJson());
    }

    @Test void emptyPasswordLeavesOriginalUntouched() throws IOException {
        var current = Files.readAllBytes(document);
        assertThrows(IllegalArgumentException.class, () -> store.updateEncrypted(PATCH, new char[0]));
        assertArrayEquals(current, Files.readAllBytes(document));
        assertFalse(Files.exists(archive));
    }
}
