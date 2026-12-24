package org.openbullet.desktop;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.bouncycastle.openpgp.*;
import org.bouncycastle.openpgp.bc.BcPGPObjectFactory;

/** Local public keys only. Untrusted file names and OpenPGP user IDs are never used as identity. */
final class TrustedKeys {
    private static final int LIMIT = 4 * 1024 * 1024;
    private final UpdateStorage storage;
    private final Path file;

    record Key(String fingerprint, Instant expires, boolean revoked, PGPPublicKeyRing ring) {
        boolean valid(Instant now) {
            return !revoked && !ring.getPublicKey().getCreationTime().toInstant().isAfter(now)
                    && (expires == null || expires.isAfter(now));
        }
    }

    record Snapshot(List<Key> keys, String revision) {}

    TrustedKeys(UpdateStorage storage) {
        this.storage = storage;
        file = storage.root.resolve("desktop.gpg");
    }

    private static List<Key> parse(byte[] bytes) throws Exception {
        var packets = new BcPGPObjectFactory(PGPUtil.getDecoderStream(new ByteArrayInputStream(bytes)));
        List<Key> keys = new ArrayList<>();
        Set<Long> identifiers = new HashSet<>();
        for (Object packet; (packet = packets.nextObject()) != null;) {
            if (!(packet instanceof PGPPublicKeyRing ring) || !ring.getPublicKey().isMasterKey())
                throw new GeneralSecurityException("Expected public key");
            for (var k : ring) {
                if (!identifiers.add(k.getKeyID())) throw new GeneralSecurityException("Duplicate key");
            }
            var key = ring.getPublicKey();
            var expires = key.getValidSeconds() == 0 ? null
                    : key.getCreationTime().toInstant().plusSeconds(key.getValidSeconds());
            keys.add(new Key(HexFormat.of().withUpperCase().formatHex(key.getFingerprint()),
                    expires, key.hasRevocation(), ring));
        }
        if (keys.isEmpty()) throw new GeneralSecurityException("Empty keyring");
        return List.copyOf(keys);
    }

    static Key inspect(Path path) throws Exception {
        var keys = parse(ReleaseSignature.read(path, LIMIT));
        if (keys.size() != 1 || !keys.getFirst().valid(Instant.now()))
            throw new GeneralSecurityException("Expected one active primary key");
        return keys.getFirst();
    }

    Snapshot load() throws Exception {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return new Snapshot(List.of(), "");
        byte[] bytes = ReleaseSignature.read(file, LIMIT);
        return new Snapshot(parse(bytes), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    }

    void change(Snapshot expected, Key retire, Key add, String confirmed) throws Exception {
        storage.exclusive(() -> {
            var current = load();
            if (!current.revision.equals(expected.revision)) throw new IOException("Stale keyring");
            var keys = new ArrayList<>(current.keys);
            if (retire != null && !keys.removeIf(k -> k.fingerprint.equals(retire.fingerprint)))
                throw new IOException("Missing key");
            if (add != null) {
                if (!add.valid(Instant.now()) || !add.fingerprint.equalsIgnoreCase(confirmed.replaceAll("\\s", ""))
                        || current.keys.stream().anyMatch(k -> k.fingerprint.equals(add.fingerprint)))
                    throw new GeneralSecurityException("Fingerprint mismatch or duplicate");
                keys.add(add);
            }
            if (keys.isEmpty()) {
                Files.delete(file);
            } else {
                var out = new ByteArrayOutputStream();
                for (var key : keys) key.ring.encode(out);
                if (out.size() > LIMIT) throw new IOException("Keyring too large");
                var encoded = out.toByteArray();
                var saved = parse(encoded);
                if (!saved.stream().map(Key::fingerprint).toList().equals(keys.stream().map(Key::fingerprint).toList()))
                    throw new GeneralSecurityException("Unexpected keyring");
                storage.replace("desktop.gpg", encoded);
            }
            return null;
        });
    }
}
