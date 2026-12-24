package org.openbullet.desktop;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.openbullet.desktop.DesktopInstaller.*;

/** Small event records outlive the corresponding cached installers. */
final class UpdateArchive {
    enum Event { STARTED, INSTALLED, RESTORED, FAILED, REMOVED, LEGACY }
    record Entry(String id, Instant time, Event event, Plan plan, boolean available) {}
    private final Path root;

    UpdateArchive(Path root) { this.root = root; }

    private Path session(String id) throws IOException {
        if (!id.matches("run-[0-9]+")) throw new IOException("Invalid session");
        return root.resolve(id);
    }

    private boolean completed(Path dir) {
        return Files.isDirectory(dir, NOFOLLOW_LINKS)
                && Files.isRegularFile(dir.resolve("finished"), NOFOLLOW_LINKS);
    }

    void record(Path dir, Plan plan, Event event) throws IOException {
        String id = dir.getFileName().toString();
        if (!session(id).equals(dir)) throw new IOException("Invalid session");
        Path history = Files.createDirectories(root.resolve("history"));
        Path temp = Files.createTempFile(history, "event-", ".tmp");
        Files.writeString(temp, id + "\n" + Instant.now() + "\n" + event + "\n" + plan.encode());
        Files.move(temp, history.resolve(UUID.randomUUID() + ".event"), StandardCopyOption.ATOMIC_MOVE);
    }

    List<Entry> list() throws IOException {
        var entries = new ArrayList<Entry>();
        Set<String> seen = new HashSet<>();
        if (!Files.isDirectory(root)) return entries;
        var history = root.resolve("history");
        if (Files.isDirectory(history, NOFOLLOW_LINKS)) {
            try (var files = Files.newDirectoryStream(history, "*.event")) {
                for (Path file : files) {
                    if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) > 1024) continue;
                    try {
                        var rows = Files.readAllLines(file);
                        if (rows.size() != 7) continue;
                        String id = rows.getFirst();
                        var dir = session(id);
                        var plan = new Plan(rows.get(3), rows.get(4), rows.get(5), rows.get(6));
                        var event = Event.valueOf(rows.get(2));
                        entries.add(new Entry(id, Instant.parse(rows.get(1)), event, plan,
                                (event == Event.INSTALLED || event == Event.RESTORED) && completed(dir)));
                        if (event == Event.INSTALLED || event == Event.RESTORED) seen.add(id);
                    } catch (IOException | RuntimeException ignored) { /* Isolate malformed records. */ }
                }
            }
        }
        try (var dirs = Files.newDirectoryStream(root, "run-*")) {
            for (var dir : dirs) {
                String id = dir.getFileName().toString();
                if (seen.contains(id) || !id.matches("run-[0-9]+") || !completed(dir)) continue;
                try {
                    entries.add(new Entry(id, Files.getLastModifiedTime(dir.resolve("finished")).toInstant(),
                            Event.LEGACY, Plan.read(dir), true));
                } catch (IOException | RuntimeException ignored) { /* Unrecognized backup. */ }
            }
        }
        entries.sort(Comparator.comparing(Entry::time).reversed());
        return entries;
    }

    enum Action { VERIFY, REMOVE, REVERT }

    Path manage(Entry entry, Action action) throws Exception {
        try (var channel = FileChannel.open(root.resolve("update.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE); var lock = channel.tryLock()) {
            var dir = session(entry.id);
            if (lock == null || !entry.available || !completed(dir)
                    || !Files.notExists(root.resolve("pending-desktop"), NOFOLLOW_LINKS)
                    || !Files.notExists(root.resolve("pending.json"), NOFOLLOW_LINKS)
                    || !entry.plan.equals(Plan.read(dir))) throw new IOException("Protected backup");
            if (action == Action.REMOVE) {
                cleanup(dir);
                record(dir, entry.plan, Event.REMOVED);
                return null;
            }
            var plan = entry.plan;
            if (action == Action.VERIFY) {
                if (!plan.equals(Plan.verified(dir, plan.previous(), plan.next())))
                    throw new IOException("Package mismatch");
                return null;
            }
            if (!Files.isSameFile(image(), runningImage())
                    || !plan.next().equals(System.getProperty("jpackage.app-version")))
                throw new IOException("Wrong installed version");
            // Do not execute an archived launcher. Stage a new copy of the running image.
            var fresh = Files.createTempDirectory(root, "run-");
            try {
                for (String version : List.of(plan.previous(), plan.next())) {
                    var folder = Files.createDirectory(fresh.resolve(version));
                    for (String name : List.of("SHA256SUMS", "SHA256SUMS.asc", UpdatePackages.name(version))) {
                        var source = dir.resolve(version).resolve(name);
                        if (!Files.isRegularFile(source, NOFOLLOW_LINKS)) throw new IOException("Missing asset");
                        Files.copy(source, folder.resolve(name));
                    }
                }
                if (!plan.equals(Plan.verified(fresh, plan.previous(), plan.next())))
                    throw new IOException("Package mismatch");
                copyImage(image(), fresh.resolve("image"));
                new NativeMachine(fresh, fresh.resolve("image"), plan).check(plan.next());
                Files.writeString(fresh.resolve("plan"), plan.encode(), StandardOpenOption.CREATE_NEW);
                return fresh;
            } catch (Exception failure) {
                cleanup(fresh);
                throw failure;
            }
        }
    }
}
