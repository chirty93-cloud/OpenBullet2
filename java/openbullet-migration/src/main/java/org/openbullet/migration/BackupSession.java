package org.openbullet.migration;

import org.openbullet.database.DatabaseBackup;
import org.openbullet.settings.SettingsBackup;
import org.openbullet.settings.ThemeBackup;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Offline set of three encrypted archives. Keep the expected ID and verification key outside the set. */
public record BackupSession(Path directory, UUID id) {
    private static final int MAGIC = 0x4f424d01; // OBM v1
    private static final String MANIFEST = "session.obm";
    private static final List<String> FILES = List.of("OpenBulletSettings.json.enc", "OpenBullet.db.enc", "Themes.obt");
    private static final int BODY = Integer.BYTES + 2 * Long.BYTES + 32 * FILES.size();
    private static final int SIGNATURE = 64;

    public BackupSession {
        directory = directory.toAbsolutePath();
        Objects.requireNonNull(id);
    }

    /** Single-directory layout only. For configured hosts use ApplicationBootstrap.Prepared.createBackup. */
    public static BackupSession create(Path source, Path destination, PrivateKey signingKey,
                                       char[] settingsPassword, char[] databasePassword, char[] themesPassword)
            throws IOException, GeneralSecurityException, SQLException {
        return create(source, source.resolve("OpenBullet.db"), destination, signingKey,
                settingsPassword, databasePassword, themesPassword);
    }

    static BackupSession create(Path source, Path database, Path destination, PrivateKey signingKey,
                                char[] settingsPassword, char[] databasePassword, char[] themesPassword)
            throws IOException, GeneralSecurityException, SQLException {
        if (!Files.isRegularFile(database, NOFOLLOW_LINKS)) {
            throw new IOException("Expected an existing SQLite database");
        }
        var signer = Signature.getInstance("Ed25519");
        signer.initSign(signingKey);
        var session = new BackupSession(destination, UUID.randomUUID());
        if (!Files.isDirectory(source.resolve("Themes"), NOFOLLOW_LINKS)) {
            throw new IOException("Expected an existing Themes directory");
        }
        var owned = new ArrayList<Path>();
        var dir = Files.createDirectory(session.directory());
        owned.add(dir);
        try {
            new SettingsBackup(source).saveNew(dir.resolve(FILES.get(0)), settingsPassword);
            owned.add(dir.resolve(FILES.get(0)));
            DatabaseBackup.saveEncrypted(database, dir.resolve(FILES.get(1)), databasePassword);
            owned.add(dir.resolve(FILES.get(1)));
            ThemeBackup.save(source.resolve("Themes"), dir.resolve(FILES.get(2)), themesPassword);
            owned.add(dir.resolve(FILES.get(2)));

            var data = ByteBuffer.allocate(BODY + SIGNATURE);
            data.putInt(MAGIC).putLong(session.id.getMostSignificantBits()).putLong(session.id.getLeastSignificantBits());
            for (String file : FILES) data.put(digest(dir.resolve(file), null));
            signer.update(data.array(), 0, BODY);
            data.put(signer.sign());
            var manifest = dir.resolve(MANIFEST);
            try (var out = Files.newOutputStream(manifest, CREATE_NEW)) {
                owned.add(manifest);
                out.write(data.array());
            }
            return session;
        } catch (IOException | GeneralSecurityException | SQLException | RuntimeException error) {
            for (var path : owned.reversed()) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException cleanup) {
                    error.addSuppressed(cleanup);
                }
            }
            throw error;
        }
    }

    /** Check the signed identity and each ciphertext without passwords, decryption or temporary files. */
    public void verify(PublicKey trustedKey) throws IOException, GeneralSecurityException {
        checkArchives(authenticate(trustedKey), null);
    }

    private void checkArchives(ByteBuffer manifest, Path destination) throws IOException, GeneralSecurityException {
        for (String file : FILES) {
            var expected = new byte[32];
            manifest.get(expected);
            Path copy = destination == null ? null : destination.resolve(file);
            var actual = digest(directory.resolve(file), copy);
            if (!MessageDigest.isEqual(expected, actual)) throw new IOException("Session mismatch for " + file);
        }
    }

    /** Verify each ciphertext as it is copied. Only the verified private copies are decrypted. */
    public MigrationRehearsal.ThemeReport rehearse(PublicKey trustedKey, Path trustedReference, Path privateWorkDirectory,
                                                   char[] settingsPassword, char[] databasePassword, char[] themesPassword)
            throws IOException, GeneralSecurityException, SQLException {
        var manifest = authenticate(trustedKey);
        try (var work = MigrationRehearsal.Workspace.create(privateWorkDirectory)) {
            var dir = work.directory();
            checkArchives(manifest, dir);
            var backups = new MigrationRehearsal.EncryptedBackups(
                    dir.resolve(FILES.get(0)), dir.resolve(FILES.get(1)), dir.resolve(FILES.get(2)));
            return MigrationRehearsal.runEncrypted(backups, trustedReference, dir,
                    settingsPassword, databasePassword, themesPassword);
        }
    }

    private ByteBuffer authenticate(PublicKey key) throws IOException, GeneralSecurityException {
        Path path = directory.resolve(MANIFEST);
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS) || !Files.isRegularFile(path, NOFOLLOW_LINKS)) {
            throw new IOException("Expected a regular session manifest");
        }
        byte[] bytes;
        try (var input = Files.newInputStream(path, NOFOLLOW_LINKS)) {
            bytes = input.readNBytes(BODY + SIGNATURE + 1);
        }
        if (bytes.length != BODY + SIGNATURE) throw new IOException("Invalid manifest size");
        var verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(key);
        verifier.update(bytes, 0, BODY);
        if (!verifier.verify(bytes, BODY, SIGNATURE)) throw new SignatureException("Invalid manifest signature");
        var data = ByteBuffer.wrap(bytes);
        if (data.getInt() != MAGIC || !id.equals(new UUID(data.getLong(), data.getLong()))) {
            throw new IOException("Unexpected backup session");
        }
        return data;
    }

    private static byte[] digest(Path source, Path copy) throws IOException, GeneralSecurityException {
        if (!Files.isRegularFile(source, NOFOLLOW_LINKS)) throw new IOException("Expected a regular archive");
        var hash = MessageDigest.getInstance("SHA-256");
        try (var input = new DigestInputStream(Files.newInputStream(source, NOFOLLOW_LINKS), hash);
             var output = copy == null ? OutputStream.nullOutputStream() : Files.newOutputStream(copy, CREATE_NEW)) {
            input.transferTo(output);
        }
        return hash.digest();
    }
}
