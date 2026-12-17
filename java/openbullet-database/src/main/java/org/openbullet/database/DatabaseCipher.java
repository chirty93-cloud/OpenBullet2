package org.openbullet.database;

import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.StreamingAead;
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingKey;
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming;
import com.google.crypto.tink.util.SecretBytes;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import static com.google.crypto.tink.streamingaead.PredefinedStreamingAeadParameters.AES256_GCM_HKDF_1MB;

/** Version 1: OBD, version byte, 16-byte PBKDF2 salt, then a Tink stream bound to that header. */
final class DatabaseCipher {
    private static final int MAGIC_V1 = 0x4f424401;
    private static final int HEADER_SIZE = 20;
    private static final SecureRandom RANDOM = new SecureRandom();

    private DatabaseCipher() {}

    static void encrypt(Path source, Path target, char[] password) throws IOException {
        byte[] header = new byte[HEADER_SIZE];
        RANDOM.nextBytes(header);
        ByteBuffer.wrap(header).putInt(MAGIC_V1);
        var cipher = derive(password, header);
        try (var output = Files.newOutputStream(target)) {
            output.write(header);
            try (var encrypted = cipher.newEncryptingStream(output, header)) {
                Files.copy(source, encrypted);
            }
        } catch (GeneralSecurityException ex) {
            throw new IOException("Cannot encrypt database backup", ex);
        }
    }

    /** Consume through EOF to authenticate the final segment. Only use a private staging file or a sink. */
    static void decrypt(Path source, OutputStream target, char[] password) throws IOException {
        try (var input = Files.newInputStream(source)) {
            byte[] header = input.readNBytes(HEADER_SIZE);
            if (header.length != HEADER_SIZE || ByteBuffer.wrap(header).getInt() != MAGIC_V1) {
                throw new IOException("Incomplete or unsupported database backup");
            }
            try (var decrypted = derive(password, header).newDecryptingStream(input, header)) {
                decrypted.transferTo(target);
            }
        } catch (GeneralSecurityException ex) {
            throw new IOException("Cannot decrypt database backup", ex);
        }
    }

    private static StreamingAead derive(char[] password, byte[] header) throws IOException {
        if (password == null || password.length == 0) throw new IllegalArgumentException("Password required");
        var spec = new PBEKeySpec(password, Arrays.copyOfRange(header, 4, HEADER_SIZE), 600_000, 256);
        try {
            var factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] material = factory.generateSecret(spec).getEncoded();
            try {
                var secret = SecretBytes.copyFrom(material, InsecureSecretKeyAccess.get());
                return AesGcmHkdfStreaming.create(AesGcmHkdfStreamingKey.create(AES256_GCM_HKDF_1MB, secret));
            } finally {
                Arrays.fill(material, (byte) 0);
            }
        } catch (GeneralSecurityException ex) {
            throw new IOException("Cannot derive database backup key", ex);
        } finally {
            spec.clearPassword();
        }
    }
}
