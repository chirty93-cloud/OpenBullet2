package org.openbullet.settings;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** A fully flushed candidate is published under a known name before the commit. */
final class HistoryArchive {
    static final int MAX_BYTES = 8 * 1024 * 1024;
    private final Path archive;
    private final Path pending;

    HistoryArchive(Path path) {
        archive = path.toAbsolutePath().normalize();
        pending = archive.resolveSibling("PreferenceHistory.enc.pending");
    }

    boolean exists() {
        return !Files.notExists(archive, NOFOLLOW_LINKS) || !Files.notExists(pending, NOFOLLOW_LINKS);
    }

    static byte[] read(Path path) throws IOException {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > MAX_BYTES)
            throw new IOException("Invalid history file");
        try (var input = Files.newInputStream(path, NOFOLLOW_LINKS)) {
            var bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("History too large");
            return bytes;
        }
    }

    PreferenceHistory.History recover(char[] password) throws IOException, GeneralSecurityException {
        boolean committed = !Files.notExists(archive, NOFOLLOW_LINKS);
        var result = PreferenceHistory.decode(read(committed ? archive : pending), password);
        if (!committed) {
            Files.createLink(archive, pending);
        }
        // Never delete the only valid candidate on a failed authentication.
        if (Files.isRegularFile(pending, NOFOLLOW_LINKS)) Files.delete(pending);
        return result;
    }

    void publish(byte[] bytes, PreferenceHistory.History expected, char[] password, boolean replace)
            throws IOException, GeneralSecurityException {
        Files.createDirectories(archive.getParent());
        if (Files.isSymbolicLink(archive)) throw new IOException("Invalid archive location");
        stage(bytes);
        try {
            var candidate = read(pending);
            if (!Arrays.equals(bytes, candidate) || !expected.equals(PreferenceHistory.decode(candidate, password)))
                throw new IOException("History verification failed");
            if (replace) Files.move(pending, archive, ATOMIC_MOVE, REPLACE_EXISTING);
            else Files.createLink(archive, pending);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    void stage(byte[] bytes) throws IOException {
        try (var next = new SettingsFiles.PendingFile(pending, ByteBuffer.wrap(bytes))) {
            next.publishNew();
        }
    }

    void requireExternal(Path file) throws IOException {
        Path path = file.toAbsolutePath().normalize();
        if (!path.getFileName().toString().endsWith(".enc") || path.equals(archive)
                || (!Files.notExists(path, NOFOLLOW_LINKS) && Files.exists(archive) && Files.isSameFile(path, archive)))
            throw new IOException("Choose a separate .enc file");
    }
}
