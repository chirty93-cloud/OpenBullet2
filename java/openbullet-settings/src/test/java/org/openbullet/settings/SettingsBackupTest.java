package org.openbullet.settings;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.crypto.AEADBadTagException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class SettingsBackupTest {
    @TempDir Path directory;
    private final char[] password = "test-only-Łódź".toCharArray();
    private Path document;
    private Path snapshot;
    private SettingsBackup backup;

    @BeforeEach
    void prepare() throws IOException {
        document = directory.resolve("OpenBulletSettings.json");
        snapshot = directory.resolve("OpenBulletSettings.json.enc");
        backup = new SettingsBackup(directory);
        Files.writeString(document, """
                { "Other": [null, 1.20, "Żółć"], "CustomizationSettings": {"Theme":"Light"} }
                """);
    }

    @Test
    void recoversExactBytesAfterDeletionOrDamageWithoutConsumingBackup() throws Exception {
        byte[] expected = Files.readAllBytes(document);
        backup.save(password);
        Files.delete(document);
        backup.verify(password);
        assertFalse(Files.exists(document));
        new SettingsBackup(directory).restore(password);
        assertArrayEquals(expected, Files.readAllBytes(document));
        Files.writeString(document, "{");
        backup.restore(password);
        assertArrayEquals(expected, Files.readAllBytes(document));
    }

    @Test
    void fullRestoreLeavesTheSeparateWebBackupAlone() throws Exception {
        backup.save(password);
        var store = new CustomizationStore(directory);
        store.update("{\"theme\":\"A\"}");
        store.update("{\"theme\":\"B\"}");
        var webBackup = directory.resolve("CustomizationSettings.web.bak.json");
        byte[] saved = Files.readAllBytes(webBackup);
        Files.writeString(document, "{}");
        backup.restore(password);
        assertTrue(Files.readString(document).contains("Żółć"));
        assertArrayEquals(saved, Files.readAllBytes(webBackup));
    }

    @Test
    void newSaltAndNonceOnEverySave() throws Exception {
        backup.save(password);
        var first = Files.readAllBytes(snapshot);
        backup.save(password);
        var second = Files.readAllBytes(snapshot);
        assertFalse(Arrays.equals(first, 4, 20, second, 4, 20));
        assertFalse(Arrays.equals(first, 20, 32, second, 20, 32));
    }

    @Test
    void rejectsWrongPasswordAndTamperingWithoutOverwritingLiveFile() throws Exception {
        backup.save(password);
        Files.writeString(document, "{}");
        assertThrows(AEADBadTagException.class, () -> backup.restore("wrong".toCharArray()));
        var bytes = Files.readAllBytes(snapshot);
        bytes[32] ^= 1;
        Files.write(snapshot, bytes);
        assertThrows(AEADBadTagException.class, () -> backup.restore(password));
        assertEquals("{}", Files.readString(document));
    }

    @Test
    void rejectsUnknownVersionTruncatedOrAbsentBackup() throws Exception {
        var original = Files.readAllBytes(document);
        assertThrows(NoSuchFileException.class, () -> backup.restore(password));
        Files.write(snapshot, new byte[3]);
        assertThrows(IOException.class, () -> backup.restore(password));
        Files.write(snapshot, new byte[80]);
        assertThrows(IOException.class, () -> backup.restore(password));
        assertArrayEquals(original, Files.readAllBytes(document));
    }

    @Test
    void badOrMissingSourceDoesNotReplaceGoodSnapshot() throws Exception {
        backup.save(password);
        byte[] expected = Files.readAllBytes(snapshot);
        Files.writeString(document, "{\"x\":1,\"x\":2}");
        assertThrows(IllegalArgumentException.class, () -> backup.save(password));
        Files.delete(document);
        assertThrows(NoSuchFileException.class, () -> backup.save(password));
        assertArrayEquals(expected, Files.readAllBytes(snapshot));
    }

    @Test
    void refusesEmptyPasswordBeforeWriting() {
        assertThrows(IllegalArgumentException.class, () -> backup.save(new char[0]));
        assertFalse(Files.exists(snapshot));
    }

    @Test
    void restoresIndependentDotNet10Vector() throws Exception {
        // Fixed salt and nonce for this fixture only. .NET Rfc2898DeriveBytes.Pbkdf2 + AesGcm.
        Files.write(snapshot, Base64.getDecoder().decode(
                "T0JTAQQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh+W0jcUuuIBlQaTKd6UUaiJYtFdnMCHzQkfEizk"
                + "kP4TOsN8p7iaa4ScxPTmiNpfXeL6QixpyIYGzIy7xuNKkHZ5wU0wT8LWnfu/FjYaK24py9Hx9bmu"));
        backup.restore("próba-2026".toCharArray());
        assertEquals("""
                {"Other":{"note":"Żółć"},"CustomizationSettings":{"Theme":"Noc"}}
                """.strip(), Files.readString(document));
    }
}
