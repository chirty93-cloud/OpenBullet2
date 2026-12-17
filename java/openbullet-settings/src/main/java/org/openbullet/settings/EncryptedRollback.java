package org.openbullet.settings;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.function.Function;

/** One authenticated partial snapshot. Callers hold SettingsFiles.LOCK across the entire edit. */
record EncryptedRollback<T>(Path path, SettingsCipher cipher, Function<String, T> parse) {
    T read(char[] passphrase) throws IOException, GeneralSecurityException {
        byte[] plaintext = cipher.decrypt(SettingsFiles.read(path), passphrase);
        try {
            return parse.apply(SettingsFiles.decode(plaintext));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    void commit(Path document, String edited, String previous, char[] passphrase)
            throws IOException, GeneralSecurityException {
        // A wrong password or damaged snapshot must not silently destroy the last recovery point.
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) read(passphrase);
        byte[] plaintext = previous.getBytes(StandardCharsets.UTF_8);
        try {
            var bytes = cipher.encrypt(plaintext, passphrase);
            SettingsFiles.commitWithBackup(document, edited, path, ByteBuffer.wrap(bytes));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }
}
