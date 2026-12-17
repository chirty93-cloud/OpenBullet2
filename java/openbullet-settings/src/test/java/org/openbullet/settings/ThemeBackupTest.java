package org.openbullet.settings;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ThemeBackupTest {
    @TempDir Path root;
    Path source, archive, destination;
    final char[] password = "test-only-Łódź".toCharArray();

    @BeforeEach void setup() throws IOException {
        source = Files.createDirectory(root.resolve("Themes"));
        archive = root.resolve("themes.enc");
        destination = root.resolve("restored");
    }

    @Test void preservesNamesAndBytesWithoutOtherFiles() throws Exception {
        byte[] css = {0, 42, -1, 13, 10};
        Files.write(source.resolve("Łąka.2.css"), css);
        Files.createFile(source.resolve("Noc.css"));
        Files.writeString(source.resolve("private.json"), "private");
        Files.createFile(Files.createDirectory(source.resolve("nested")).resolve("theme.css"));
        ThemeBackup.save(source, archive, password);
        byte[] bytes = Files.readAllBytes(archive);
        assertArrayEquals(new byte[]{'O','B','T',1}, Arrays.copyOf(bytes, 4));
        assertEquals(2, ThemeBackup.verify(archive, password));
        assertFalse(Files.exists(destination));
        Files.delete(source.resolve("Łąka.2.css"));
        assertEquals(2, ThemeBackup.restore(archive, password, destination));
        var restored = new ThemeStore(destination);
        assertEquals(List.of("Noc", "Łąka.2"), restored.names());
        assertArrayEquals(css, restored.read("Łąka.2"));
        assertArrayEquals(new byte[0], restored.read("Noc"));
        assertFalse(Files.exists(destination.resolve("private.json")));
        assertFalse(Files.exists(destination.resolve("nested")));
        assertArrayEquals(bytes, Files.readAllBytes(archive));
    }

    @Test void emptyDirectoryRoundTripsWithRandomizedEncryption() throws Exception {
        var other = root.resolve("another.enc");
        ThemeBackup.save(source, archive, password);
        ThemeBackup.save(source, other, password);
        assertFalse(Arrays.equals(Files.readAllBytes(archive), Files.readAllBytes(other)));
        assertEquals(0, ThemeBackup.restore(archive, password, destination));
        assertTrue(Files.isDirectory(destination));
    }

    @Test void neverOverwritesArchiveOrDestination() throws Exception {
        Files.createFile(source.resolve("Noc.css"));
        ThemeBackup.save(source, archive, password);
        var original = Files.readAllBytes(archive);
        assertThrows(FileAlreadyExistsException.class, () -> ThemeBackup.save(source, archive, password));
        assertArrayEquals(original, Files.readAllBytes(archive));
        var file = Files.writeString(Files.createDirectory(destination).resolve("Noc.css"), "keep");
        assertThrows(FileAlreadyExistsException.class, () -> ThemeBackup.restore(archive, password, destination));
        assertEquals("keep", Files.readString(file));
    }

    @Test void rejectsWrongPasswordAndTamperingBeforeCreatingDirectory() throws Exception {
        ThemeBackup.save(source, archive, password);
        assertThrows(GeneralSecurityException.class,
                () -> ThemeBackup.restore(archive, "wrong".toCharArray(), destination));
        var bytes = Files.readAllBytes(archive);
        bytes[bytes.length - 1] ^= 1;
        Files.write(archive, bytes);
        assertThrows(GeneralSecurityException.class, () -> ThemeBackup.verify(archive, password));
        assertThrows(GeneralSecurityException.class, () -> ThemeBackup.restore(archive, password, destination));
        assertFalse(Files.exists(destination));
    }

    @Test void rejectsAppearanceBackup() throws Exception {
        Files.write(archive, SettingsCipher.APPEARANCE.encrypt(new byte[4], password));
        assertThrows(IOException.class, () -> ThemeBackup.restore(archive, password, destination));
        assertFalse(Files.exists(destination));
    }

    private void writeEntries(String... names) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(names.length);
            for (String name : names) {
                var utf8 = name.getBytes(StandardCharsets.UTF_8);
                out.writeInt(utf8.length);
                out.write(utf8);
                out.writeInt(0);
            }
        }
        Files.write(archive, SettingsCipher.THEMES.encrypt(bytes.toByteArray(), password));
    }

    @Test void rejectsUnsafeNameEvenAfterAuthentication() throws Exception {
        writeEntries("Noc", "../outside");
        assertThrows(IllegalArgumentException.class, () -> ThemeBackup.restore(archive, password, destination));
        assertFalse(Files.exists(root.resolve("outside.css")));
        assertFalse(Files.exists(destination));
    }

    @Test void rejectsNamesDifferingOnlyInCase() throws Exception {
        writeEntries("Noc", "noc");
        assertThrows(IOException.class, () -> ThemeBackup.restore(archive, password, destination));
        assertFalse(Files.exists(destination));
    }

    @Test void rejectsMalformedLengthsAndTrailingBytes() throws Exception {
        for (byte[] bytes : List.of(new byte[]{0,0,0,1,127,-1,-1,-1}, new byte[5], new byte[]{-1,-1,-1,-1})) {
            Files.write(archive, SettingsCipher.THEMES.encrypt(bytes, password));
            assertThrows(IOException.class, () -> ThemeBackup.restore(archive, password, destination));
            assertFalse(Files.exists(destination));
        }
    }

    @Test void refusesOversizeInputBeforePublishing() throws Exception {
        try (var channel = Files.newByteChannel(source.resolve("large.css"),
                java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE)) {
            channel.position(32L * 1024 * 1024);
            channel.write(java.nio.ByteBuffer.wrap(new byte[1]));
        }
        assertThrows(IOException.class, () -> ThemeBackup.save(source, archive, password));
        assertFalse(Files.exists(archive));
    }

    @Test void failedWriteCleansOnlyCreatedFiles() throws IOException {
        var sibling = Files.writeString(root.resolve("keep.css"), "keep");
        assertThrows(IOException.class, () -> ThemeStore.create(destination, List.of("A", "B"), (name, path) -> {
            Files.writeString(path, "partial");
            if (name.equals("B")) throw new IOException("simulated failure");
        }));
        assertFalse(Files.exists(destination));
        assertEquals("keep", Files.readString(sibling));
    }
}
