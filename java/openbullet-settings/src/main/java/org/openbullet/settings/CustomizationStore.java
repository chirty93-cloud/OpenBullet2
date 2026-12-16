package org.openbullet.settings;

import java.io.IOException;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

/** Local UTF-8 appearance preferences in a trusted, application-owned directory. */
public final class CustomizationStore {
    // Serialize read-modify-write across store instances, including aliases of the same directory.
    private static final Object LOCK = new Object();
    private final Path document;
    private final Path backup;

    public CustomizationStore(Path directory) {
        document = directory.toAbsolutePath().resolve("OpenBulletSettings.json");
        backup = document.resolveSibling("CustomizationSettings.web.bak.json");
    }

    /** Missing files yield defaults without creating a directory or a document. */
    public CustomizationSettings load() throws IOException {
        synchronized (LOCK) {
            return CustomizationSettings.fromDocument(currentDocument());
        }
    }

    /** Save the previous four web fields before committing an actual change. */
    public CustomizationSettings update(String webPatch) throws IOException {
        synchronized (LOCK) {
            String current = currentDocument();
            var before = CustomizationSettings.fromDocument(current);
            String edited = CustomizationSettings.updateDocument(current, webPatch);
            var after = CustomizationSettings.fromDocument(edited);
            if (before.webJson().equals(after.webJson())) return before;

            Files.createDirectories(document.getParent());
            // Prepare both files before replacing either. Each move is individually atomic.
            try (var next = new PendingFile(document, edited);
                 var previous = new PendingFile(backup, before.webJson())) {
                previous.commit();
                next.commit();
            }
            return after;
        }
    }

    /** Reapply the last backup without rolling back desktop fields or consuming the backup. */
    public CustomizationSettings restore() throws IOException {
        synchronized (LOCK) {
            String current = currentDocument();
            var before = CustomizationSettings.fromDocument(current);
            String restored = CustomizationSettings.restoreDocument(current, read(backup));
            var after = CustomizationSettings.fromDocument(restored);
            if (!before.webJson().equals(after.webJson())) {
                try (var next = new PendingFile(document, restored)) {
                    next.commit();
                }
            }
            return after;
        }
    }

    private String currentDocument() throws IOException {
        try {
            return read(document);
        } catch (NoSuchFileException missing) {
            return "{}";
        }
    }

    private static String read(Path file) throws IOException {
        if (Files.isSymbolicLink(file)) throw new IOException("Refusing to read a settings symlink");
        return Files.readString(file);
    }

    private static final class PendingFile implements AutoCloseable {
        private final Path target;
        private final Path temp;

        PendingFile(Path target, String json) throws IOException {
            if (Files.isSymbolicLink(target)) throw new IOException("Refusing to replace a settings symlink");
            this.target = target;
            var data = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(json));
            temp = Files.createTempFile(target.getParent(), ".appearance-", ".tmp");
            try (var channel = FileChannel.open(temp, WRITE)) {
                while (data.hasRemaining()) channel.write(data);
                channel.force(true);
            } catch (IOException | RuntimeException error) {
                Files.deleteIfExists(temp);
                throw error;
            }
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
