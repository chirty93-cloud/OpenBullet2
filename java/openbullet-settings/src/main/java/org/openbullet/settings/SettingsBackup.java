package org.openbullet.settings;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * One encrypted snapshot of the complete local settings document.
 * The caller owns the passphrase and should clear it after use.
 */
public final class SettingsBackup {
    // Format v1: OBS, version, salt, nonce, ciphertext, authentication tag.
    private static final int MAGIC_V1 = 0x4f425301;
    private static final int SALT_SIZE = 16;
    private static final int NONCE_SIZE = 12;
    private static final int HEADER_SIZE = Integer.BYTES + SALT_SIZE + NONCE_SIZE;
    private static final int TAG_SIZE = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Path document;
    private final Path snapshot;

    public SettingsBackup(Path directory) {
        document = SettingsFiles.document(directory);
        snapshot = document.resolveSibling("OpenBulletSettings.json.enc");
    }

    /** Explicitly replaces the previous snapshot, preserving the original UTF-8 bytes. */
    public void save(char[] passphrase) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            byte[] plaintext = SettingsFiles.read(document);
            try {
                validate(plaintext);
                var salt = new byte[SALT_SIZE];
                var nonce = new byte[NONCE_SIZE];
                RANDOM.nextBytes(salt);
                RANDOM.nextBytes(nonce);
                byte[] header = ByteBuffer.allocate(HEADER_SIZE).putInt(MAGIC_V1).put(salt).put(nonce).array();
                var cipher = cipher(Cipher.ENCRYPT_MODE, passphrase, salt, nonce);
                cipher.updateAAD(header);
                var output = ByteBuffer.allocate(HEADER_SIZE + cipher.getOutputSize(plaintext.length));
                output.put(header);
                cipher.doFinal(ByteBuffer.wrap(plaintext), output);
                SettingsFiles.replace(snapshot, output.array());
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    /** Checks authentication and document validity without writing any files. */
    public void verify(char[] passphrase) throws IOException, GeneralSecurityException {
        recover(passphrase, false);
    }

    /** Overwrites all sections, including later changes, only after successful verification. */
    public void restore(char[] passphrase) throws IOException, GeneralSecurityException {
        recover(passphrase, true);
    }

    private void recover(char[] passphrase, boolean restore) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            byte[] bytes = SettingsFiles.read(snapshot);
            var input = ByteBuffer.wrap(bytes);
            if (bytes.length < HEADER_SIZE + TAG_SIZE || input.getInt() != MAGIC_V1) {
                throw new IOException("Incomplete or unsupported settings backup");
            }
            var salt = new byte[SALT_SIZE];
            var nonce = new byte[NONCE_SIZE];
            input.get(salt).get(nonce);
            var cipher = cipher(Cipher.DECRYPT_MODE, passphrase, salt, nonce);
            cipher.updateAAD(bytes, 0, HEADER_SIZE);
            byte[] plaintext = cipher.doFinal(bytes, HEADER_SIZE, input.remaining());
            try {
                validate(plaintext);
                if (restore) SettingsFiles.replace(document, plaintext);
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    private static void validate(byte[] bytes) throws IOException {
        CustomizationSettings.fromDocument(SettingsFiles.decode(bytes));
    }

    private static Cipher cipher(int mode, char[] passphrase, byte[] salt, byte[] nonce)
            throws GeneralSecurityException {
        if (passphrase == null || passphrase.length == 0) {
            throw new IllegalArgumentException("A backup passphrase is required");
        }
        var spec = new PBEKeySpec(passphrase, salt, 600_000, 256);
        try {
            var factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] key = factory.generateSecret(spec).getEncoded();
            try {
                var cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_SIZE * 8, nonce));
                return cipher;
            } finally {
                Arrays.fill(key, (byte) 0);
            }
        } finally {
            spec.clearPassword();
        }
    }
}
