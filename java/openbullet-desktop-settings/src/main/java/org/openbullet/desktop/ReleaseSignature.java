package org.openbullet.desktop;

import org.bouncycastle.bcpg.HashAlgorithmTags;
import org.bouncycastle.bcpg.sig.KeyFlags;
import org.bouncycastle.openpgp.*;
import org.bouncycastle.openpgp.bc.BcPGPObjectFactory;
import org.bouncycastle.openpgp.bc.BcPGPPublicKeyRingCollection;
import org.bouncycastle.openpgp.operator.bc.BcPGPContentVerifierBuilderProvider;

import java.io.*;
import java.nio.file.*;
import java.security.GeneralSecurityException;
import java.time.Instant;

/** The local keyring, never the download, defines which release keys are trusted. */
final class ReleaseSignature {
    private static InputStream decode(byte[] bytes) throws IOException {
        return PGPUtil.getDecoderStream(new ByteArrayInputStream(bytes));
    }

    private static void require(boolean valid) throws GeneralSecurityException {
        if (!valid) throw new GeneralSecurityException("Untrusted release signature");
    }

    private static void active(PGPPublicKey key, Instant now) throws GeneralSecurityException {
        var created = key.getCreationTime().toInstant();
        require(!created.isAfter(now) && !key.hasRevocation()
                && (key.getValidSeconds() == 0 || now.isBefore(created.plusSeconds(key.getValidSeconds()))));
    }

    private static boolean bound(PGPPublicKey primary, PGPPublicKey signing) throws PGPException {
        var bindings = signing.getSignaturesOfType(PGPSignature.SUBKEY_BINDING);
        var provider = new BcPGPContentVerifierBuilderProvider();
        while (bindings.hasNext()) {
            var binding = bindings.next();
            var fields = binding.getHashedSubPackets();
            if (fields == null || (fields.getKeyFlags() & KeyFlags.SIGN_DATA) == 0) continue;
            binding.init(provider, primary);
            if (!binding.verifyCertification(primary, signing)) continue;
            for (var packets : new PGPSignatureSubpacketVector[]{fields, binding.getUnhashedSubPackets()}) {
                if (packets == null) continue;
                for (var back : packets.getEmbeddedSignatures()) {
                    if (back.getSignatureType() != PGPSignature.PRIMARYKEY_BINDING) continue;
                    back.init(provider, signing);
                    if (back.verifyCertification(primary, signing)) return true;
                }
            }
        }
        return false;
    }

    static void verify(byte[] keys, byte[] signature, byte[] manifest, Instant now) throws Exception {
        var rings = new BcPGPPublicKeyRingCollection(decode(keys));
        var packets = new BcPGPObjectFactory(decode(signature));
        var first = packets.nextObject();
        require(first instanceof PGPSignatureList && packets.nextObject() == null);
        var signatures = (PGPSignatureList) first;
        require(signatures.size() == 1);
        var signed = signatures.get(0);
        require(signed.getSignatureType() == PGPSignature.BINARY_DOCUMENT
                && signed.getHashAlgorithm() == HashAlgorithmTags.SHA256);
        var fields = signed.getHashedSubPackets();
        require(fields != null && fields.getSignatureCreationTime() != null);
        var created = fields.getSignatureCreationTime().toInstant();
        long ttl = fields.getSignatureExpirationTime();
        require(!created.isAfter(now) && (ttl == 0 || now.isBefore(created.plusSeconds(ttl))));
        var ring = rings.getPublicKeyRing(signed.getKeyID());
        require(ring != null);
        var key = ring.getPublicKey(signed.getKeyID());
        active(ring.getPublicKey(), now);
        active(key, now);
        require(!created.isBefore(key.getCreationTime().toInstant()));
        require(key.isMasterKey() || bound(ring.getPublicKey(), key));
        signed.init(new BcPGPContentVerifierBuilderProvider(), key);
        signed.update(manifest);
        require(signed.verify());
    }

    static byte[] read(Path path, int limit) throws IOException {
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            var bytes = stream.readNBytes(limit + 1);
            if (bytes.length == 0 || bytes.length > limit) throw new IOException("Invalid release metadata");
            return bytes;
        }
    }

    /** Entry point for the optional offline CLI. */
    public static void main(String[] args) throws Exception {
        UpdatePackages.verify(Path.of(args[0]), args[1], Path.of(args[2]));
    }
}
