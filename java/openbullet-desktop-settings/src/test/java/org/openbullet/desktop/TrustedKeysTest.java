package org.openbullet.desktop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.security.GeneralSecurityException;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class TrustedKeysTest {
    @TempDir Path root;

    private byte[] resource(String name) throws Exception {
        try (var in = getClass().getResourceAsStream("/release-signatures/" + name)) {
            return in.readAllBytes();
        }
    }

    private TrustedKeys.Key key(String name) throws Exception {
        return TrustedKeys.inspect(Files.write(root.resolve(name), resource(name + ".asc")));
    }

    private void verify(String name) throws Exception {
        ReleaseSignature.verify(Files.readAllBytes(root.resolve("desktop.gpg")),
                resource(name + ".sig.asc"), resource("SHA256SUMS"), Instant.now());
    }

    @Test void overlappingTrustThenRetirement() throws Exception {
        var keys = new TrustedKeys(new UpdateStorage(root));
        var first = key("primary");
        var second = key("subkey");
        keys.change(keys.load(), null, first, first.fingerprint().toLowerCase(java.util.Locale.ROOT));
        keys.change(keys.load(), null, second, second.fingerprint());
        assertEquals(2, keys.load().keys().size());
        verify("primary");
        verify("subkey");
        keys.change(keys.load(), first, null, "");
        verify("subkey");
        assertThrows(GeneralSecurityException.class, () -> verify("primary"));
        keys.change(keys.load(), second, null, "");
        assertTrue(keys.load().keys().isEmpty());
    }

    @Test void atomicRotationChecksFingerprintAndConcurrentChanges() throws Exception {
        var keys = new TrustedKeys(new UpdateStorage(root));
        var first = key("primary");
        var next = key("subkey");
        var stale = keys.load();
        keys.change(stale, null, first, first.fingerprint());
        var initial = keys.load();
        assertThrows(IOException.class, () -> keys.change(stale, first, next, next.fingerprint()));
        assertThrows(GeneralSecurityException.class, () -> keys.change(initial, first, next, first.fingerprint()));
        assertThrows(GeneralSecurityException.class, () -> keys.change(initial, null, first, first.fingerprint()));
        assertEquals(initial.revision(), keys.load().revision());
        keys.change(initial, first, next, next.fingerprint());
        verify("subkey");
        assertThrows(GeneralSecurityException.class, () -> verify("primary"));
    }

    @Test void rejectsNonKeyAndLocksTrustDuringRecovery() throws Exception {
        var store = new TrustedKeys(new UpdateStorage(root));
        assertThrows(Exception.class, () -> TrustedKeys.inspect(Files.write(root.resolve("sig"), resource("primary.sig.asc"))));
        var first = key("primary");
        for (String journal : new String[]{"pending.json", "pending-desktop"}) {
            Files.createFile(root.resolve(journal));
            assertThrows(IOException.class, () -> store.change(store.load(), null, first, first.fingerprint()));
            Files.delete(root.resolve(journal));
        }
        assertTrue(store.load().keys().isEmpty());
    }
}
