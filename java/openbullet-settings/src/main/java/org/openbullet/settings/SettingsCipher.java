package org.openbullet.settings;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Distinct authenticated headers keep full documents and partial snapshots separate. */
enum SettingsCipher {
    HISTORY(0x4f424801),     // OBH v1
    DOCUMENT(0x4f425301),    // OBS v1
    PREFERENCES(0x4f425001), // OBP v1
    APPEARANCE(0x4f424101),  // OBA v1
    THEMES(0x4f425401);      // OBT v1

    private final int magic;
    private static final int SALT_SIZE = 16;
    private static final int NONCE_SIZE = 12;
    private static final int HEADER_SIZE = Integer.BYTES + SALT_SIZE + NONCE_SIZE;
    private static final int TAG_SIZE = 16;
    static final int OVERHEAD = HEADER_SIZE + TAG_SIZE;
    private static final SecureRandom RANDOM = new SecureRandom();

    SettingsCipher(int magic) {
        this.magic = magic;
    }

    byte[] encrypt(byte[] plaintext, char[] passphrase) throws GeneralSecurityException {
        var salt = new byte[SALT_SIZE];
        var nonce = new byte[NONCE_SIZE];
        RANDOM.nextBytes(salt);
        RANDOM.nextBytes(nonce);
        byte[] header = ByteBuffer.allocate(HEADER_SIZE).putInt(magic).put(salt).put(nonce).array();
        var cipher = cipher(Cipher.ENCRYPT_MODE, passphrase, salt, nonce);
        cipher.updateAAD(header);
        var output = ByteBuffer.allocate(HEADER_SIZE + cipher.getOutputSize(plaintext.length));
        output.put(header);
        cipher.doFinal(ByteBuffer.wrap(plaintext), output);
        return output.array();
    }

    byte[] decrypt(byte[] bytes, char[] passphrase) throws IOException, GeneralSecurityException {
        var input = ByteBuffer.wrap(bytes);
        if (bytes.length < HEADER_SIZE + TAG_SIZE || input.getInt() != magic) {
            throw new IOException("Incomplete or unsupported settings backup");
        }
        var salt = new byte[SALT_SIZE];
        var nonce = new byte[NONCE_SIZE];
        input.get(salt).get(nonce);
        var cipher = cipher(Cipher.DECRYPT_MODE, passphrase, salt, nonce);
        cipher.updateAAD(bytes, 0, HEADER_SIZE);
        return cipher.doFinal(bytes, HEADER_SIZE, input.remaining());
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
