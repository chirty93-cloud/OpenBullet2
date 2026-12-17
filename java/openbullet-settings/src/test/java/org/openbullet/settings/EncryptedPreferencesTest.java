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

class EncryptedPreferencesTest {
    @TempDir Path directory;
    private static final String PATCH = "{\"Culture\":\"pl-PL\"}";
    private static final String NEXT = "{\"Culture\":\"fr\"}";
    private final char[] password = "test-only-Łódź".toCharArray();
    private LocalPreferencesStore store;
    private Path document, archive, plain;

    @BeforeEach void setup() throws IOException {
        store = new LocalPreferencesStore(directory);
        document = directory.resolve("OpenBulletSettings.json");
        archive = directory.resolve("LocalPreferences.bak.json.enc");
        plain = directory.resolve("LocalPreferences.bak.json");
        Files.writeString(document, """
                {"GeneralSettings":{"Culture":"de","Private":"local","WarnConfigNotSaved":false}}
                """);
    }

    @Test void archivesOnlyFourFieldsAndRestoresWithoutRevertingAppearance() throws Exception {
        var before = store.load();
        store.updateEncrypted(PATCH, password);
        var bytes = Files.readAllBytes(archive);
        assertArrayEquals(new byte[]{'O','B','P',1}, Arrays.copyOf(bytes, 4));
        var json = SettingsFiles.decode(SettingsCipher.PREFERENCES.decrypt(bytes, password));
        assertEquals(JsonParser.parseString("""
                {"Culture":"de","WarnConfigNotSaved":false,"WarnDangerousConfig":true,"UpdateChannel":0}
                """), JsonParser.parseString(json));
        try (var files = Files.list(directory)) {
            assertEquals(Set.of(document, archive), Set.copyOf(files.toList()));
        }
        var current = Files.readAllBytes(document);
        store.verifyEncrypted(password);
        assertArrayEquals(current, Files.readAllBytes(document));
        var appearance = new CustomizationStore(directory);
        appearance.update("{\"theme\":\"Łąka\"}");
        assertEquals(before, store.restoreEncrypted(password));
        assertEquals("Łąka", appearance.load().theme());
        assertTrue(Files.readString(document).contains("\"Private\":\"local\""));
        assertArrayEquals(bytes, Files.readAllBytes(archive));
    }

    @Test void wrongPasswordCannotReplaceOrRestoreExistingBackup() throws Exception {
        store.updateEncrypted(PATCH, password);
        var saved = Files.readAllBytes(archive);
        var current = Files.readAllBytes(document);
        var wrong = "other".toCharArray();
        assertThrows(GeneralSecurityException.class, () -> store.updateEncrypted(NEXT, wrong));
        assertThrows(GeneralSecurityException.class, () -> store.restoreEncrypted(wrong));
        assertArrayEquals(current, Files.readAllBytes(document));
        assertArrayEquals(saved, Files.readAllBytes(archive));
    }

    @Test void tamperedBackupNeverFallsBackToPlaintext() throws Exception {
        store.update(PATCH);
        var old = Files.readAllBytes(plain);
        store.updateEncrypted(NEXT, password);
        var saved = Files.readAllBytes(archive);
        saved[saved.length - 1] ^= 1;
        Files.write(archive, saved);
        assertThrows(GeneralSecurityException.class, () -> store.verifyEncrypted(password));
        assertThrows(GeneralSecurityException.class, () -> store.restoreEncrypted(password));
        assertEquals("fr", store.load().culture());
        assertArrayEquals(old, Files.readAllBytes(plain));
    }

    @Test void fullAndPartialArchivesAreNotInterchangeable() throws Exception {
        var full = new SettingsBackup(directory);
        var snapshot = directory.resolve("OpenBulletSettings.json.enc");
        store.updateEncrypted(PATCH, password);
        full.save(password);
        var complete = Files.readAllBytes(snapshot);
        Files.write(snapshot, Files.readAllBytes(archive));
        Files.write(archive, complete);
        assertThrows(IOException.class, () -> full.restore(password));
        assertThrows(IOException.class, () -> store.restoreEncrypted(password));
        assertEquals("pl-PL", store.load().culture());
    }

    @Test void authenticatedButIncompleteSnapshotCannotReplaceValues() throws Exception {
        Files.write(archive, SettingsCipher.PREFERENCES.encrypt(PATCH.getBytes(StandardCharsets.UTF_8), password));
        assertThrows(IllegalArgumentException.class, () -> store.verifyEncrypted(password));
        assertThrows(IllegalArgumentException.class, () -> store.restoreEncrypted(password));
        assertEquals("de", store.load().culture());
    }

    @Test void noOpPreservesBackupAndNextChangeReplacesIt() throws Exception {
        var previous = store.updateEncrypted(PATCH, password);
        var saved = Files.readAllBytes(archive);
        store.updateEncrypted(PATCH, password);
        assertArrayEquals(saved, Files.readAllBytes(archive));
        store.updateEncrypted(NEXT, password);
        assertEquals(previous, store.restoreEncrypted(password));
        assertFalse(Files.exists(plain));
    }

    @Test void emptyPasswordDoesNotWriteAnything() throws IOException {
        var before = Files.readAllBytes(document);
        assertThrows(IllegalArgumentException.class, () -> store.updateEncrypted(PATCH, new char[0]));
        assertArrayEquals(before, Files.readAllBytes(document));
        assertFalse(Files.exists(archive));
        assertFalse(Files.exists(plain));
    }
}
