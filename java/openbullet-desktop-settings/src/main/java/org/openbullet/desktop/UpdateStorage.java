package org.openbullet.desktop;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

/** Policy and mutations for one user's updater directory. */
final class UpdateStorage {
    static final long MIB = 1024L * 1024;
    record Policy(boolean enabled, int count, int days, int mib) {
        Policy {
            if (count < 1 || count > 100 || days < 1 || days > 3650 || mib < 1 || mib > 1048576)
                throw new IllegalArgumentException("Invalid retention limits");
        }
    }
    record Usage(Map<String, Long> sizes, long total, long free) {}
    record Preview(List<UpdateArchive.Entry> expired, long bytes) {}
    interface Operation<T> { T run() throws Exception; }
    final Path root;

    UpdateStorage(Path root) { this.root = root; }

    <T> T exclusive(Operation<T> operation) throws Exception {
        Files.createDirectories(root);
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) throw new IOException("Unexpected update directory");
        try (var channel = FileChannel.open(root.resolve("update.lock"), CREATE, WRITE, NOFOLLOW_LINKS);
             var lock = channel.tryLock()) {
            if (lock == null || !Files.notExists(root.resolve("pending-desktop"), NOFOLLOW_LINKS)
                    || !Files.notExists(root.resolve("pending.json"), NOFOLLOW_LINKS))
                throw new IOException("Update in progress");
            return operation.run();
        }
    }

    void replace(String name, byte[] bytes) throws IOException {
        var temp = Files.createTempFile(root, ".settings-", ".tmp");
        try {
            try (var channel = FileChannel.open(temp, WRITE)) {
                var buffer = java.nio.ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            Files.move(temp, root.resolve(name), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    Policy policy() throws IOException {
        var path = root.resolve("retention");
        if (Files.notExists(path, NOFOLLOW_LINKS)) return new Policy(false, 3, 90, 1024);
        var parts = new String(ReleaseSignature.read(path, 128), java.nio.charset.StandardCharsets.US_ASCII).split(" ");
        if (parts.length != 4 || !Set.of("true", "false").contains(parts[0])) throw new IOException("Invalid policy");
        return new Policy(Boolean.parseBoolean(parts[0]), Integer.parseInt(parts[1]),
                Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
    }

    static long size(Path dir) throws IOException {
        long[] bytes = {0};
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile()) bytes[0] = Math.addExact(bytes[0], attrs.size());
                return FileVisitResult.CONTINUE;
            }
        });
        return bytes[0];
    }

    Usage usage() throws IOException {
        var sizes = new HashMap<String, Long>();
        long total = 0;
        if (Files.isDirectory(root, NOFOLLOW_LINKS)) {
            try (var dirs = Files.newDirectoryStream(root, "run-*")) {
                for (var dir : dirs) {
                    if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) continue;
                    long bytes = size(dir);
                    sizes.put(dir.getFileName().toString(), bytes);
                    total += bytes;
                }
            }
        }
        var disk = Files.exists(root) ? root : root.getParent();
        return new Usage(Map.copyOf(sizes), total, Files.getFileStore(disk).getUsableSpace());
    }

    static void requireSpace(Path folder, long bytes) throws IOException {
        if (bytes < 0 || bytes > Files.getFileStore(folder).getUsableSpace() - 32 * MIB)
            throw new FileSystemException(folder.toString(), null, "Insufficient space");
    }

    Preview preview(Policy policy, String current, Instant now) throws IOException {
        if (!policy.enabled) return new Preview(List.of(), 0);
        var usage = usage();
        var copies = new ArrayList<UpdateArchive.Entry>();
        var seen = new HashSet<String>();
        for (var entry : new UpdateArchive(root).list()) {
            if (!entry.available() || !seen.add(entry.id())) continue;
            var dir = root.resolve(entry.id());
            if (!usage.sizes.containsKey(entry.id()) || !Files.isRegularFile(dir.resolve("plan"), NOFOLLOW_LINKS)
                    || !entry.plan().equals(DesktopInstaller.Plan.read(dir))) continue;
            copies.add(entry);
        }
        var protectedIds = new HashSet<String>();
        if (!copies.isEmpty()) protectedIds.add(copies.getFirst().id());
        copies.stream().filter(e -> e.plan().next().equals(current)).findFirst()
                .ifPresent(e -> protectedIds.add(e.id()));
        long remaining = copies.stream().mapToLong(e -> usage.sizes.get(e.id())).sum();
        int count = copies.size();
        var expired = new ArrayList<UpdateArchive.Entry>();
        long bytes = 0;
        for (var entry : copies.reversed()) {
            if (protectedIds.contains(entry.id())) continue;
            if (count > policy.count || remaining > policy.mib * MIB
                    || entry.time().isBefore(now.minus(policy.days, ChronoUnit.DAYS))) {
                long n = usage.sizes.get(entry.id());
                expired.add(entry);
                bytes += n;
                remaining -= n;
                count--;
            }
        }
        return new Preview(List.copyOf(expired), bytes);
    }

    void saveAndPrune(Policy next, Preview approved, String current) throws Exception {
        exclusive(() -> {
            var actual = preview(next, current, Instant.now());
            if (!actual.equals(approved)) throw new IOException("Preview changed");
            replace("retention", (next.enabled + " " + next.count + " " + next.days + " " + next.mib)
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            prune(actual);
            return null;
        });
    }

    private void prune(Preview preview) throws Exception {
        var archive = new UpdateArchive(root);
        for (var entry : preview.expired) archive.manageLocked(entry, UpdateArchive.Action.REMOVE);
    }

    void maintain(String current) throws Exception {
        if (policy().enabled) exclusive(() -> {
            prune(preview(policy(), current, Instant.now()));
            return null;
        });
    }
}
