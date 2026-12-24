package org.openbullet.settings;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

/** Shared coordination and atomic replacement for local settings files. */
final class SettingsFiles {
    static final Object LOCK = new Object();

    private SettingsFiles() {}

    static Path document(Path directory) {
        return directory.toAbsolutePath().resolve("OpenBulletSettings.json");
    }

    static byte[] read(Path file) throws IOException {
        if (Files.isSymbolicLink(file)) throw new IOException("Refusing to read a settings symlink");
        return Files.readAllBytes(file);
    }

    static String decode(byte[] bytes) throws IOException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    static String readText(Path file) throws IOException {
        return decode(read(file));
    }

    static void replace(Path file, byte[] bytes) throws IOException {
        try (var next = new PendingFile(file, ByteBuffer.wrap(bytes))) {
            next.commit();
        }
    }

    @FunctionalInterface
    interface Backup {
        void commit(Path document, String edited, Path legacy, String previous) throws IOException;
    }

    static void commitWithBackup(Path document, String edited, Path backup, String previousJson) throws IOException {
        commitWithBackup(document, edited, backup, StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(previousJson)));
    }

    static void commitWithBackup(Path document, String edited, Path backup, ByteBuffer previousBytes) throws IOException {
        Files.createDirectories(document.getParent());
        // Prepare both files before replacing either. Each move is individually atomic.
        try (var next = new PendingFile(document, edited);
             var previous = new PendingFile(backup, previousBytes)) {
            previous.commit();
            next.commit();
        }
    }

    static final class PendingFile implements AutoCloseable {
        private final Path target;
        private final Path temp;

        PendingFile(Path target, String json) throws IOException {
            this(target, StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(json)));
        }

        PendingFile(Path target, ByteBuffer data) throws IOException {
            if (Files.isSymbolicLink(target)) throw new IOException("Refusing to replace a settings symlink");
            this.target = target;
            temp = Files.createTempFile(target.getParent(), ".settings-", ".tmp");
            try (var channel = FileChannel.open(temp, WRITE)) {
                while (data.hasRemaining()) channel.write(data);
                channel.force(true);
            } catch (IOException | RuntimeException error) {
                Files.deleteIfExists(temp);
                throw error;
            }
        }

        Path temporaryPath() { return temp; }

        void publishNew() throws IOException {
            Files.createLink(target, temp);
        }

        void commit() throws IOException {
            Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING);
        }

        @Override
        public void close() throws IOException {
            Files.deleteIfExists(temp);
        }
    }
}
