package org.openbullet.migration;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.UUID;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Read-only command for checking a transported backup set with the JDK alone. */
public final class VerifySession {
    private VerifySession() {}

    public static void main(String[] args) {
        int status = run(args, System.out, System.err);
        if (status != 0) System.exit(status);
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        final BackupSession session;
        final PublicKey key;
        try {
            if (args.length != 3) throw new IllegalArgumentException();
            UUID id = UUID.fromString(args[1]);
            if (!id.toString().equalsIgnoreCase(args[1])) throw new IllegalArgumentException();
            session = new BackupSession(Path.of(args[0]), id);
            key = loadKey(Path.of(args[2]));
        } catch (IllegalArgumentException | IOException | GeneralSecurityException invalid) {
            err.println("Usage: VerifySession <directory> <expected-uuid> <trusted-ed25519-public-key.der>");
            return 2;
        }
        try {
            session.verify(key);
            out.println("Verified signed manifest and three archive digests for " + session.id());
            return 0;
        } catch (IOException | GeneralSecurityException failure) {
            err.println("Backup verification failed. Check the trusted key, session ID, manifest and archives.");
            return 1;
        }
    }

    private static PublicKey loadKey(Path file) throws IOException, GeneralSecurityException {
        // Canonical Ed25519 SubjectPublicKeyInfo is a 12-byte prefix and a 32-byte public key.
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) throw new IOException("Expected a regular key file");
        byte[] bytes;
        try (var input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            bytes = input.readNBytes(45);
        }
        if (bytes.length != 44) throw new IOException("Invalid key size");
        var key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(bytes));
        if (!Arrays.equals(bytes, key.getEncoded())) throw new IOException("Noncanonical public key");
        return key;
    }
}
