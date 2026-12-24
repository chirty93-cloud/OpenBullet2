package org.openbullet.settings;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PreferenceHistoryTest {
    @TempDir Path root;
    private OpenBulletSettingsService service;
    private PreferenceHistory history;
    private Path file;
    private Path archive;
    private final char[] password = "test-only-private".toCharArray();

    @BeforeEach void setup() throws Exception {
        service = new OpenBulletSettingsService(new UserDataDirectoryProvider(root, new UserDataSettingsOptions(".")));
        history = service.history();
        file = Files.writeString(root.resolve("OpenBulletSettings.json"),
                "{\"GeneralSettings\":{\"Culture\":\"pl-PL\",\"Extra\":\"private\"},\"Other\":7}");
        archive = root.resolve("PreferenceHistory.enc");
    }

    @Test void archivesOnlyEditableFieldsAndNeverWritesPlainRollback() throws Exception {
        var first = history.checkpoint(password, 10);
        assertEquals(24, first.versions().getFirst().fields().size());
        assertFalse(first.versions().getFirst().fields().containsKey("Extra"));
        assertFalse(new String(Files.readAllBytes(archive), java.nio.charset.StandardCharsets.ISO_8859_1).contains("Culture"));
        service.updatePreferences("{\"Culture\":\"en\"}", password);
        service.updateDesktop(service.load().uiSettings().desktop(), "Default", true,
                Map.of("PrimaryButton", "#80445566"), password);
        var versions = history.read(password).versions();
        assertEquals(2, versions.size());
        assertEquals("en", versions.getFirst().fields().get("Culture"));
        assertEquals("false", versions.getFirst().fields().get("WordWrap"));
        assertEquals("pl-PL", versions.getLast().fields().get("Culture"));
        assertTrue(Files.readString(file).contains("private"));
        assertFalse(Files.exists(root.resolve("LocalPreferences.bak.json")));
        assertFalse(Files.exists(root.resolve("CustomizationSettings.desktop.bak.json")));
        assertThrows(IOException.class, service::createPreferencesBackup);
    }

    @Test void appliesPersistedLimitAndDeduplicatesAcrossRestarts() throws Exception {
        history.checkpoint(password, 3);
        for (String culture : List.of("de", "fr", "it")) {
            service.updatePreferences("{\"Culture\":\"" + culture + "\"}", password);
        }
        var restart = new OpenBulletSettingsService(new UserDataDirectoryProvider(root, new UserDataSettingsOptions(".")));
        var next = restart.history().checkpoint(password, 2);
        assertEquals(List.of(4L, 3L), next.versions().stream().map(PreferenceHistory.Version::number).toList());
        assertEquals(next, history.checkpoint(password, 2));
        restart.updatePreferences("{\"Culture\":\"es\"}", password);
        restart.updatePreferences("{\"Culture\":\"fi\"}", password);
        assertEquals(List.of("es", "it"), history.read(password).versions().stream()
                .map(v -> v.fields().get("Culture")).toList());
    }

    @Test void authenticationFailureAndCorruptionLeaveBothFilesUntouched() throws Exception {
        history.checkpoint(password, 10);
        var before = Files.readString(file);
        var bytes = Files.readAllBytes(archive);
        assertThrows(GeneralSecurityException.class, () -> history.checkpoint("wrong".toCharArray(), 2));
        assertThrows(IOException.class, () -> service.updatePreferences("{\"Culture\":\"fr\"}", "wrong".toCharArray()));
        assertArrayEquals(bytes, Files.readAllBytes(archive));
        bytes[bytes.length - 1] ^= 1;
        Files.write(archive, bytes);
        assertThrows(IOException.class, () -> service.updateDesktop(service.load().uiSettings().desktop(),
                "Default", true, Map.of(), password));
        assertArrayEquals(bytes, Files.readAllBytes(archive));
        assertEquals(before, Files.readString(file));
    }

    @Test void rejectsInvalidRetentionAndEmptyPasswordBeforePublishing() {
        assertThrows(IllegalArgumentException.class, () -> history.checkpoint(password, 1));
        assertThrows(IllegalArgumentException.class, () -> history.checkpoint(password, 51));
        assertThrows(IllegalArgumentException.class, () -> history.checkpoint(new char[0], 10));
        assertFalse(history.exists());
    }

    @Test void missingArchiveDoesNotDowngradeAnOpenSession() throws Exception {
        history.checkpoint(password, 10);
        Files.delete(archive);
        String before = Files.readString(file);
        assertThrows(IOException.class, () -> service.updatePreferences("{\"Culture\":\"fr\"}"));
        assertThrows(IOException.class, () -> history.checkpoint(password, 10));
        assertEquals(before, Files.readString(file));
        assertFalse(Files.exists(root.resolve("LocalPreferences.bak.json")));
    }
}
