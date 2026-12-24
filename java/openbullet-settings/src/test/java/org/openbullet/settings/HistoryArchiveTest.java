package org.openbullet.settings;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class HistoryArchiveTest {
    @TempDir Path root;
    private static final char[] PASSWORD = "test only".toCharArray();
    private static final char[] OTHER = "separate test password".toCharArray();

    private PreferenceHistory open(Path dir) {
        return new PreferenceHistory(new UserDataDirectoryProvider(dir, new UserDataSettingsOptions(".")));
    }

    @Test void rotationPreservesVersionsAndIndependentExport() throws Exception {
        var history = open(root);
        var original = history.checkpoint(PASSWORD, 4);
        var external = root.resolve("Kopia Łódź.enc");
        history.exportArchive(external, PASSWORD);
        byte[] copy = Files.readAllBytes(external);
        assertThrows(IOException.class, () -> history.exportArchive(external, PASSWORD));
        assertEquals(original, history.changePassword(PASSWORD, OTHER));
        assertThrows(GeneralSecurityException.class, () -> open(root).read(PASSWORD));
        assertEquals(original, open(root).read(OTHER));
        assertArrayEquals(copy, Files.readAllBytes(external));
        var target = root.resolve("new");
        assertEquals(original, open(target).importArchive(external, PASSWORD, null));
        assertEquals(original, open(target).read(PASSWORD));
        assertFalse(Files.exists(target.resolve("OpenBulletSettings.json")));
    }

    @Test void mergeKeepsLocalPasswordAndLimitWithoutRepeatedImports() throws Exception {
        var history = open(root);
        history.checkpoint(PASSWORD, 2);
        Path file = Files.writeString(root.resolve("OpenBulletSettings.json"), "{\"GeneralSettings\":{}}");
        var other = root.resolve("other");
        Files.createDirectory(other);
        Files.writeString(other.resolve("OpenBulletSettings.json"), "{\"GeneralSettings\":{\"Culture\":\"pl\"}}");
        open(other).checkpoint(OTHER, 5);
        var source = other.resolve("PreferenceHistory.enc");
        var merged = history.importArchive(source, OTHER, PASSWORD);
        assertEquals(2, merged.keep());
        assertEquals(2, merged.versions().size());
        assertEquals("pl", merged.versions().getFirst().fields().get("Culture"));
        assertEquals("en", merged.versions().getLast().fields().get("Culture"));
        assertEquals(merged, history.importArchive(source, OTHER, PASSWORD));
        assertEquals(merged, history.read(PASSWORD));
        assertThrows(GeneralSecurityException.class, () -> history.read(OTHER));
        assertEquals("{\"GeneralSettings\":{}}", Files.readString(file));
    }

    @Test void refusesFailedRotationDamagedInputAndSelfImport() throws Exception {
        var history = open(root);
        history.checkpoint(PASSWORD, 3);
        var local = root.resolve("PreferenceHistory.enc");
        var source = root.resolve("copy.enc");
        var original = Files.readAllBytes(local);
        assertThrows(GeneralSecurityException.class, () -> history.changePassword(OTHER, PASSWORD));
        assertThrows(IllegalArgumentException.class, () -> history.changePassword(PASSWORD, new char[0]));
        assertThrows(IOException.class, () -> history.importArchive(local, PASSWORD, PASSWORD));
        Files.write(source, original);
        assertThrows(GeneralSecurityException.class, () -> history.importArchive(source, PASSWORD, OTHER));
        var damaged = original.clone();
        damaged[damaged.length - 1] ^= 1;
        Files.write(source, damaged);
        assertThrows(GeneralSecurityException.class, () -> history.importArchive(source, PASSWORD, PASSWORD));
        assertArrayEquals(original, Files.readAllBytes(local));
    }

    @Test void authenticatedButMalformedFieldsAreRejected() throws Exception {
        var history = open(root);
        history.checkpoint(PASSWORD, 3);
        var bytes = Files.readAllBytes(root.resolve("PreferenceHistory.enc"));
        String json = SettingsFiles.decode(SettingsCipher.HISTORY.decrypt(bytes, PASSWORD));
        String bad = json.replace("\"WordWrap\":\"false\"", "\"WordWrap\":\"invalid\"");
        var source = root.resolve("bad.enc");
        Files.write(source, SettingsCipher.HISTORY.encrypt(bad.getBytes(java.nio.charset.StandardCharsets.UTF_8), PASSWORD));
        assertThrows(IOException.class, () -> history.importArchive(source, PASSWORD, PASSWORD));
        assertArrayEquals(bytes, Files.readAllBytes(root.resolve("PreferenceHistory.enc")));
    }

    // Child process stops after verifying the staged bytes, without running cleanup.
    public static void main(String[] args) throws Exception {
        var archive = new HistoryArchive(Path.of("PreferenceHistory.enc"));
        archive.stage(Files.readAllBytes(Path.of("source.enc")));
        PreferenceHistory.decode(HistoryArchive.read(Path.of("PreferenceHistory.enc.pending")), OTHER);
        Runtime.getRuntime().halt(79);
    }

    private void interrupt() throws Exception {
        var source = root.resolve("source");
        open(source).checkpoint(OTHER, 7);
        Files.copy(source.resolve("PreferenceHistory.enc"), root.resolve("source.enc"));
        var exe = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var log = root.resolve("child.log");
        var child = new ProcessBuilder(exe.toString(), "-cp", classpath, HistoryArchiveTest.class.getName())
                .directory(root.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(child.waitFor(30, TimeUnit.SECONDS));
            assertEquals(79, child.exitValue(), Files.readString(log));
        } finally {
            if (child.isAlive()) child.destroyForcibly().waitFor();
        }
    }

    @Test void interruptedFirstWriteRecoversOnlyAfterAuthentication() throws Exception {
        interrupt();
        var history = open(root);
        assertTrue(history.exists());
        assertThrows(GeneralSecurityException.class, () -> history.read(PASSWORD));
        assertFalse(Files.exists(root.resolve("PreferenceHistory.enc")));
        assertEquals(7, history.read(OTHER).keep());
        assertFalse(Files.exists(root.resolve("PreferenceHistory.enc.pending")));
        assertEquals(7, open(root).read(OTHER).keep());
    }

    @Test void interruptedReplacementKeepsCommittedArchive() throws Exception {
        var before = open(root).checkpoint(PASSWORD, 3);
        interrupt();
        assertThrows(GeneralSecurityException.class, () -> open(root).read(OTHER));
        assertTrue(Files.exists(root.resolve("PreferenceHistory.enc.pending")));
        assertEquals(before, open(root).read(PASSWORD));
        assertFalse(Files.exists(root.resolve("PreferenceHistory.enc.pending")));
    }

    @Test void mergingOverlappingHistoriesAtCapacityIsIdempotent() throws Exception {
        var local = open(root);
        local.checkpoint(PASSWORD, 2);
        var other = Files.createDirectory(root.resolve("remote"));
        var source = Files.copy(root.resolve("PreferenceHistory.enc"), other.resolve("PreferenceHistory.enc"));
        Files.writeString(root.resolve("OpenBulletSettings.json"), "{\"GeneralSettings\":{\"Culture\":\"de\"}}");
        local.checkpoint(PASSWORD, 2);
        Files.writeString(other.resolve("OpenBulletSettings.json"), "{\"GeneralSettings\":{\"Culture\":\"fr\"}}");
        open(other).checkpoint(PASSWORD, 2);
        var merged = local.importArchive(source, PASSWORD, PASSWORD);
        assertEquals(2, merged.versions().size());
        assertEquals("fr", merged.versions().getFirst().fields().get("Culture"));
        assertEquals(merged, local.importArchive(source, PASSWORD, PASSWORD));
    }
}
