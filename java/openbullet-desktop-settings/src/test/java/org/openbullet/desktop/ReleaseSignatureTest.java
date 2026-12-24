package org.openbullet.desktop;

import java.nio.file.*;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ReleaseSignatureTest {
    @TempDir Path temp;
    private static byte[] fixture(String name) throws Exception {
        try (var stream = ReleaseSignatureTest.class.getResourceAsStream("/release-signatures/" + name)) {
            return stream.readAllBytes();
        }
    }

    @Test void verifiesGnuPgPrimaryAndSigningSubkey() throws Exception {
        for (String id : new String[]{"primary", "subkey"})
            ReleaseSignature.verify(fixture(id + ".asc"), fixture(id + ".sig.asc"),
                    fixture("SHA256SUMS"), Instant.now());
    }

    @Test void refusesOtherKeysModifiedMetadataAndMalformedSignatures() throws Exception {
        var key = fixture("primary.asc");
        var signature = fixture("primary.sig.asc");
        var data = fixture("SHA256SUMS");
        assertThrows(Exception.class, () -> ReleaseSignature.verify(key, signature, data, Instant.EPOCH));
        assertThrows(Exception.class, () -> ReleaseSignature.verify(key, fixture("subkey.sig.asc"), data, Instant.now()));
        assertThrows(Exception.class, () -> ReleaseSignature.verify(key, new byte[0], data, Instant.now()));
        data[0] ^= 1;
        assertThrows(Exception.class, () -> ReleaseSignature.verify(key, signature, data, Instant.now()));
    }

    @Test void bindsSignedBytesToLocalPlatformAndPackage() throws Exception {
        String version = "0.1.4";
        var dir = Files.createDirectory(temp.resolve(version));
        var key = Files.write(temp.resolve("desktop.gpg"), fixture("subkey.asc"));
        Files.write(dir.resolve("SHA256SUMS"), fixture("SHA256SUMS"));
        Files.write(dir.resolve("SHA256SUMS.asc"), fixture("subkey.sig.asc"));
        var installer = Files.writeString(dir.resolve(UpdatePackages.name(version)), "fixture");
        assertEquals(UpdatePackages.digest(installer), UpdatePackages.verify(temp, version, key));
        Files.writeString(installer, "tampered");
        assertThrows(java.security.GeneralSecurityException.class, () -> UpdatePackages.verify(temp, version, key));
    }
}
