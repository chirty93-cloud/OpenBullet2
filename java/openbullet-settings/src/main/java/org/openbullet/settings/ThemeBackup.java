package org.openbullet.settings;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.WRITE;

/** Offline, authenticated CSS snapshots in a trusted directory. Callers own the passphrase. */
public final class ThemeBackup {
    private static final int MAX_BYTES = 32 * 1024 * 1024;
    private static final int MAX_FILES = 4096;

    private ThemeBackup() {}

    /** Publish a new archive only. Keep the source stable for the duration of the snapshot. */
    public static void save(Path themes, Path archive, char[] passphrase)
            throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            var store = new ThemeStore(themes);
            var names = store.names();
            if (names.size() > MAX_FILES) throw new IOException("Too many themes");
            var lengths = new LinkedHashMap<String, Integer>();
            int size = Integer.BYTES;
            for (String name : names) {
                int metadata = 2 * Integer.BYTES + name.getBytes(StandardCharsets.UTF_8).length;
                long length = Files.size(store.file(name));
                if (length > MAX_BYTES - size - metadata) throw new IOException("Theme archive too large");
                lengths.put(name, (int) length);
                size += metadata + (int) length;
            }
            var buffer = ByteBuffer.allocate(size);
            try {
                buffer.putInt(names.size());
                for (String name : names) {
                    var bytes = name.getBytes(StandardCharsets.UTF_8);
                    buffer.putInt(bytes.length).put(bytes);
                    var path = store.file(name);
                    int length = lengths.get(name);
                    buffer.putInt(length);
                    try (var input = Files.newInputStream(path, NOFOLLOW_LINKS)) {
                        int n = input.readNBytes(buffer.array(), buffer.position(), length);
                        if (n != length || input.read() != -1) throw new IOException("Theme size changed");
                        buffer.position(buffer.position() + n);
                    }
                }
                var encrypted = SettingsCipher.THEMES.encrypt(buffer.array(), passphrase);
                try (var pending = new SettingsFiles.PendingFile(archive.toAbsolutePath(), ByteBuffer.wrap(encrypted))) {
                    pending.publishNew();
                }
            } finally {
                Arrays.fill(buffer.array(), (byte) 0);
            }
        }
    }

    /** Authenticate the entire archive and validate its entries without creating files. */
    public static int verify(Path archive, char[] passphrase) throws IOException, GeneralSecurityException {
        return recover(archive, passphrase, null);
    }

    /** Restore into a new directory only. Return the number of restored files. */
    public static int restore(Path archive, char[] passphrase, Path destination)
            throws IOException, GeneralSecurityException {
        return recover(archive, passphrase, java.util.Objects.requireNonNull(destination));
    }

    private static int recover(Path archive, char[] passphrase, Path destination)
            throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            int limit = MAX_BYTES + SettingsCipher.OVERHEAD;
            if (!Files.isRegularFile(archive, NOFOLLOW_LINKS) || Files.size(archive) > limit) {
                throw new IOException("Expected a bounded regular theme archive");
            }
            byte[] encrypted;
            try (var input = Files.newInputStream(archive, NOFOLLOW_LINKS)) {
                encrypted = input.readNBytes(limit + 1);
            }
            if (encrypted.length > limit) throw new IOException("Theme archive too large");
            byte[] plaintext = SettingsCipher.THEMES.decrypt(encrypted, passphrase);
            try {
                var entries = parse(ByteBuffer.wrap(plaintext));
                if (destination != null) {
                    ThemeStore.create(destination, entries.keySet(), (name, target) -> {
                        var css = entries.get(name);
                        try (var out = Files.newOutputStream(target, WRITE, NOFOLLOW_LINKS)) {
                            out.write(plaintext, css.arrayOffset(), css.remaining());
                        }
                    });
                }
                return entries.size();
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    private static Map<String, ByteBuffer> parse(ByteBuffer data) throws IOException {
        var entries = new TreeMap<String, ByteBuffer>(String.CASE_INSENSITIVE_ORDER);
        int count = length(data, MAX_FILES);
        for (int i = 0; i < count; i++) {
            var nameBytes = field(data);
            String name = StandardCharsets.UTF_8.newDecoder().decode(nameBytes).toString();
            ThemeStore.validate(name);
            if (entries.putIfAbsent(name, field(data)) != null) throw new IOException("Ambiguous theme names");
        }
        if (data.hasRemaining()) throw new IOException("Trailing theme data");
        return entries;
    }

    private static ByteBuffer field(ByteBuffer data) throws IOException {
        int size = length(data, data.remaining() - Integer.BYTES);
        var field = data.slice(data.position(), size);
        data.position(data.position() + size);
        return field;
    }

    private static int length(ByteBuffer data, int max) throws IOException {
        if (data.remaining() < Integer.BYTES) throw new IOException("Incomplete theme archive");
        int value = data.getInt();
        if (value < 0 || value > max) throw new IOException("Invalid theme archive length");
        return value;
    }
}
