package org.openbullet.migration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VerifySessionTest {
    @TempDir Path root;
    private final UUID id = UUID.randomUUID();
    private Path dir, keyFile, manifest;
    private PublicKey key;

    @BeforeEach void signedFixture() throws Exception {
        dir = Files.createDirectory(root.resolve("Kopia Łódź"));
        var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        key = pair.getPublic();
        keyFile = Files.write(root.resolve("trusted.der"), key.getEncoded());
        manifest = dir.resolve("session.obm");
        // Opaque test data deliberately cannot be decrypted. This check covers transport only.
        var body = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(body)) {
            data.writeBytes("OBM");
            data.writeByte(1);
            data.writeLong(id.getMostSignificantBits());
            data.writeLong(id.getLeastSignificantBits());
            for (var file : List.of("OpenBulletSettings.json.enc", "OpenBullet.db.enc", "Themes.obt")) {
                var path = Files.writeString(dir.resolve(file), "opaque-" + file);
                data.write(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
            }
        }
        var signer = Signature.getInstance("Ed25519");
        signer.initSign(pair.getPrivate());
        signer.update(body.toByteArray());
        body.writeBytes(signer.sign());
        Files.write(manifest, body.toByteArray());
    }

    private int command(String... args) {
        var stdout = new ByteArrayOutputStream();
        var stderr = new ByteArrayOutputStream();
        int status = VerifySession.run(args, new PrintStream(stdout), new PrintStream(stderr));
        assertEquals(status == 0, stdout.toString().contains(id.toString()));
        assertEquals(status != 0, stderr.size() > 0);
        return status;
    }

    @Test void verifiesWithMigrationClassesOnly() throws Exception {
        var classes = Path.of(VerifySession.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        var launcher = Path.of(System.getProperty("java.home"), "bin", executable);
        // Keep the Unicode directory in the native working path instead of the launcher's argument encoding.
        var process = new ProcessBuilder(launcher.toString(), "-cp", classes.toString(), VerifySession.class.getName(),
                ".", id.toString(), "../trusted.der").directory(dir.toFile()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertEquals(0, process.waitFor(), output);
        assertTrue(output.contains(id.toString()), output);
    }

    @Test void leavesEveryFileUnchanged() throws Exception {
        var session = new BackupSession(dir, id);
        var original = Files.readAllBytes(manifest);
        session.verify(key);
        assertEquals(0, command(dir.toString(), id.toString(), keyFile.toString()));
        assertArrayEquals(original, Files.readAllBytes(manifest));
        try (var files = Files.list(dir)) {
            assertEquals(4, files.count());
        }
        session.verify(key);
    }

    @ParameterizedTest
    @ValueSource(strings = {"OpenBulletSettings.json.enc", "OpenBullet.db.enc", "Themes.obt", "session.obm"})
    void detectsModifiedAndMissingFiles(String name) throws Exception {
        var file = dir.resolve(name);
        Files.writeString(file, "altered");
        assertEquals(1, command(dir.toString(), id.toString(), keyFile.toString()));
        Files.delete(file);
        assertThrows(IOException.class, () -> new BackupSession(dir, id).verify(key));
    }

    @Test void rejectsOtherKeyAndOtherSession() throws Exception {
        assertEquals(1, command(dir.toString(), UUID.randomUUID().toString(), keyFile.toString()));
        Files.write(keyFile, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().getPublic().getEncoded());
        assertEquals(1, command(dir.toString(), id.toString(), keyFile.toString()));
    }

    @Test void distinguishesInvalidArgumentsFromVerificationFailure() throws Exception {
        assertEquals(2, command());
        assertEquals(2, command(dir.toString(), "1-1-1-1-1", keyFile.toString()));
        Files.write(keyFile, Arrays.copyOf(key.getEncoded(), key.getEncoded().length + 1));
        assertEquals(2, command(dir.toString(), id.toString(), keyFile.toString()));
        Files.delete(keyFile);
        assertEquals(2, command(dir.toString(), id.toString(), keyFile.toString()));
    }
}
