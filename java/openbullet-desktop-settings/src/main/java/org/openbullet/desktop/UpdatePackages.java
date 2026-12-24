package org.openbullet.desktop;

import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;
import java.util.Set;
import java.util.function.DoubleConsumer;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Release files are always addressed by tag and platform, never by feed-provided URLs. */
final class UpdatePackages {
    static final boolean WINDOWS = File.separatorChar == '\\';
    private static final Set<String> HOSTS = Set.of("github.com", "release-assets.githubusercontent.com",
            "objects.githubusercontent.com", "github-releases.githubusercontent.com");
    private static final int MAX_PACKAGE = 256 * 1024 * 1024;
    private static final String MANIFEST = "SHA256SUMS";

    static String name(String version) {
        DesktopUpdates.parts(version);
        return "OpenBulletDesktop-" + version + (WINDOWS ? "-windows-x64.msi" : "-linux-x64.deb");
    }

    static void download(Path dir, String version, DoubleConsumer progress) throws IOException {
        var base = DesktopUpdates.page(version).replace("/tag/", "/download/") + "/";
        Files.createDirectory(dir.resolve(version));
        for (String file : new String[]{MANIFEST, MANIFEST + ".asc", name(version)}) {
            boolean packageFile = file.equals(name(version));
            fetch(URI.create(base + file), dir.resolve(version).resolve(file),
                    packageFile ? MAX_PACKAGE : 65536, packageFile ? progress : ignored -> {});
        }
    }

    static boolean allowed(URI uri) {
        return "https".equals(uri.getScheme()) && uri.getHost() != null && HOSTS.contains(uri.getHost())
                && uri.getUserInfo() == null && uri.getPort() == -1;
    }

    private static void fetch(URI uri, Path path, int max, DoubleConsumer progress) throws IOException {
        for (int redirects = 0; redirects <= 3 && allowed(uri); redirects++) {
            var connection = (HttpsURLConnection) uri.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("User-Agent", "OpenBulletDesktop");
            try {
                int status = connection.getResponseCode();
                if (Set.of(301, 302, 303, 307, 308).contains(status)) {
                    uri = uri.resolve(connection.getHeaderField("Location"));
                    continue;
                }
                if (status != 200) throw new IOException("Asset unavailable");
                long size = connection.getContentLengthLong();
                UpdateStorage.requireSpace(path.getParent(), size < 0 ? max : size);
                try (var input = connection.getInputStream()) {
                    transfer(input, path, connection.getContentLengthLong(), max, progress);
                }
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Unexpected redirect");
    }

    static void transfer(InputStream input, Path path, long length, int max, DoubleConsumer progress)
            throws IOException {
        if (length > max) throw new IOException("Oversized asset");
        try (var output = Files.newOutputStream(path, CREATE_NEW)) {
            byte[] buffer = new byte[65536];
            long total = 0;
            for (int n; (n = input.read(buffer)) != -1;) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                if ((total += n) > max) throw new IOException("Oversized asset");
                output.write(buffer, 0, n);
                progress.accept(length > 0 ? (double) total / length : -1);
            }
            if (total == 0 || length >= 0 && total != length) throw new IOException("Incomplete asset");
        }
    }

    static String digest(Path file) throws IOException, GeneralSecurityException {
        var hash = MessageDigest.getInstance("SHA-256");
        try (var input = new DigestInputStream(Files.newInputStream(file), hash)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(hash.digest());
    }

    static String verify(Path root, String version, Path keyring) throws Exception {
        var folder = root.resolve(version);
        var file = folder.resolve(name(version));
        var manifest = folder.resolve(MANIFEST);
        var signature = folder.resolve(MANIFEST + ".asc");
        for (var item : new Path[]{keyring, file, manifest, signature})
            if (!Files.isRegularFile(item, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing asset");
        byte[] content = ReleaseSignature.read(manifest, 65536);
        ReleaseSignature.verify(ReleaseSignature.read(keyring, 4 * 1024 * 1024),
                ReleaseSignature.read(signature, 65536), content, java.time.Instant.now());
        String hash = digest(file);
        String filename = file.getFileName().toString();
        var rows = new String(content, java.nio.charset.StandardCharsets.US_ASCII).lines()
                .filter(row -> row.endsWith("  " + filename)).toList();
        if (!rows.equals(java.util.List.of(hash + "  " + filename)))
            throw new GeneralSecurityException("Unexpected digest");
        return hash;
    }
}
