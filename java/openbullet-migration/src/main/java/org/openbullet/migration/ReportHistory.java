package org.openbullet.migration;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.openbullet.database.CoreIntegrityRepository.Report;
import org.openbullet.migration.ApplicationBootstrap.Host;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

/** One directory per database and host. Never echo arbitrary report fields. */
final class ReportHistory {
    private static final int LIMIT = 16384;
    private ReportHistory() {}

    private record Snapshot(Host host, boolean valid, String config, String diagnose,
                            String integrity, Report counts, Instant recordedAt, boolean indexed) {}

    private static void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException("Invalid report");
    }

    private static long number(Map<?, ?> stage, String key) {
        Object value = stage.get(key);
        require(value instanceof Long n && n >= 0);
        return (Long) value;
    }

    private static Report counts(Map<?, ?> stage) {
        if (!stage.containsKey("tablesChecked")) {
            require(!stage.containsKey("invalidIds") && !stage.containsKey("foreignKeyViolations"));
            return null;
        }
        var result = new Report(Math.toIntExact(number(stage, "tablesChecked")),
                number(stage, "invalidIds"), number(stage, "foreignKeyViolations"));
        require(result.tablesChecked() > 0);
        return result;
    }

    private static String status(Map<?, ?> stage, boolean config, boolean skipped) {
        String status = (String) stage.get("status");
        var counts = counts(stage);
        if (skipped) require("skipped".equals(status) && counts == null && !stage.containsKey("error"));
        else if (stage.containsKey("error")) {
            require(stage.get("error") instanceof String code && !code.isBlank()
                    && "failed".equals(status) && counts == null);
        } else {
            require(config == (counts == null));
            require((config || counts.valid() ? "passed" : "failed").equals(status));
        }
        return status;
    }

    // Reports contain only a top-level object and flat stage objects.
    private static Map<String, Object> object(JsonReader reader, boolean root) throws IOException {
        var fields = new HashMap<String, Object>();
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            require(!fields.containsKey(name));
            Object value = switch (reader.peek()) {
                case BEGIN_OBJECT -> {
                    require(root);
                    yield object(reader, false);
                }
                case STRING -> reader.nextString();
                case BOOLEAN -> reader.nextBoolean();
                case NUMBER -> Long.valueOf(reader.nextString());
                default -> throw new IllegalArgumentException("Invalid report value");
            };
            fields.put(name, value);
        }
        reader.endObject();
        return fields;
    }

    private static byte[] bytes(Path path) throws IOException {
        require(Files.isRegularFile(path, NOFOLLOW_LINKS));
        try (var input = Files.newInputStream(path, NOFOLLOW_LINKS)) {
            var bytes = input.readNBytes(LIMIT + 1);
            require(bytes.length <= LIMIT);
            return bytes;
        }
    }

    private static Snapshot read(Path path) throws IOException {
        return parse(bytes(path));
    }

    private static Snapshot parse(byte[] bytes) throws IOException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        var reader = new JsonReader(new StringReader(text));
        reader.setStrictness(Strictness.STRICT);
        var data = object(reader, true);
        require(reader.peek() == JsonToken.END_DOCUMENT);
        require("report".equals(data.get("command")));
        var host = Host.valueOf((String) data.get("host"));
        var config = status((Map<?, ?>) data.get("config"), true, false);
        var skipped = !config.equals("passed");
        var diagnose = status((Map<?, ?>) data.get("diagnose"), false, skipped);
        var full = (Map<?, ?>) data.get("integrity");
        var integrity = status(full, false, skipped);
        boolean valid = !skipped && diagnose.equals("passed") && integrity.equals("passed");
        require(Boolean.valueOf(valid).equals(data.get("valid")));
        require(!data.containsKey("archiveVersion") || Long.valueOf(1).equals(data.get("archiveVersion")));
        return new Snapshot(host, valid, config, diagnose, integrity, counts(full),
                data.containsKey("recordedAt") ? Instant.parse((String) data.get("recordedAt")) : null,
                data.containsKey("archiveVersion"));
    }

    static JsonObject compare(Path before, Path after) throws IOException {
        var previous = read(before);
        var current = read(after);
        require(previous.host == current.host);
        var json = difference(previous, current);
        json.addProperty("command", "compare");
        json.addProperty("host", current.host.name());
        json.addProperty("valid", current.valid && !json.get("trend").getAsString().equals("unknown")
                && !json.get("trend").getAsString().equals("regression"));
        return json;
    }

    private static JsonObject difference(Snapshot previous, Snapshot current) {
        var json = new JsonObject();
        if (current.recordedAt != null) json.addProperty("recordedAt", current.recordedAt.toString());
        json.addProperty("config", current.config);
        json.addProperty("diagnose", current.diagnose);
        json.addProperty("integrity", current.integrity);
        if (current.counts != null) {
            json.addProperty("tablesChecked", current.counts.tablesChecked());
            json.addProperty("invalidIds", current.counts.invalidIds());
            json.addProperty("foreignKeyViolations", current.counts.foreignKeyViolations());
        }
        if (previous != null) {
            json.addProperty("previousConfig", previous.config);
            json.addProperty("previousDiagnose", previous.diagnose);
            json.addProperty("previousIntegrity", previous.integrity);
        }
        String trend = "unknown";
        if (current.counts != null && previous == null) trend = "baseline";
        else if (previous != null && current.counts != null && previous.counts != null
                && current.counts.tablesChecked() == previous.counts.tablesChecked()) {
            long ids = current.counts.invalidIds() - previous.counts.invalidIds();
            long keys = current.counts.foreignKeyViolations() - previous.counts.foreignKeyViolations();
            json.addProperty("invalidIdsDelta", ids);
            json.addProperty("foreignKeyViolationsDelta", keys);
            trend = ids > 0 || keys > 0 ? "regression" : ids < 0 || keys < 0 ? "improvement" : "unchanged";
        }
        json.addProperty("trend", trend);
        return json;
    }

    private static final String REPORT = "report-[0-9]{10}\\.json";

    private static List<Path> entries(Path directory) throws IOException {
        require(Files.isDirectory(directory, NOFOLLOW_LINKS));
        try (var paths = Files.list(directory)) {
            return paths.filter(path -> path.getFileName().toString().matches(REPORT))
                    .sorted().toList();
        }
    }

    private static final String MANIFEST = ".history.sha256";

    private record Entry(Path path, Snapshot snapshot, byte[] hash) {
        long number() {
            return Long.parseLong(path.getFileName().toString().substring(7, 17));
        }
    }

    private record Archive(List<Entry> entries, boolean verified) {}

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    // Fixed-width filenames and binary hashes bind each report to its sequence number.
    private static byte[] checksum(List<Entry> entries) {
        var digest = sha256();
        for (var entry : entries) {
            digest.update(entry.path.getFileName().toString().getBytes(StandardCharsets.US_ASCII));
            digest.update(entry.hash);
        }
        return HexFormat.of().formatHex(digest.digest()).getBytes(StandardCharsets.US_ASCII);
    }

    private static Archive inspect(Path directory) throws IOException {
        return inspect(directory, entries(directory));
    }

    private static Archive inspect(Path directory, List<Path> paths) throws IOException {
        var records = new ArrayList<Entry>();
        for (var path : paths) {
            var content = bytes(path);
            var entry = new Entry(path, parse(content), sha256().digest(content));
            require(entry.snapshot.recordedAt != null && entry.number() > 0);
            if (!records.isEmpty()) {
                var previous = records.getLast();
                require(previous.number() + 1 == entry.number() && previous.snapshot.host == entry.snapshot.host);
            }
            records.add(entry);
        }
        var manifest = directory.resolve(MANIFEST);
        boolean indexed = !Files.notExists(manifest, NOFOLLOW_LINKS);
        if (indexed) {
            require(!records.isEmpty() && MessageDigest.isEqual(bytes(manifest), checksum(records)));
        } else {
            require(records.isEmpty() || records.getFirst().number() == 1);
            require(records.stream().noneMatch(entry -> entry.snapshot.indexed));
        }
        return new Archive(records, indexed);
    }

    static JsonObject verification(int count, boolean verified) {
        var json = new JsonObject();
        json.addProperty("command", "verify-history");
        json.addProperty("reportsVerified", verified ? count : 0);
        json.addProperty("valid", verified);
        return json;
    }

    static JsonObject verify(Path directory) throws IOException {
        var archive = open(directory);
        return verification(archive.entries.size(), archive.verified);
    }

    enum Step { PREPARED, LINKED, MOVED, COMMITTED, CLEANED, RESTORED, UNLINKED }

    private static List<Path> rotations(Path directory) throws IOException {
        require(Files.isDirectory(directory, NOFOLLOW_LINKS));
        try (var paths = Files.list(directory)) {
            return paths.filter(path -> path.getFileName().toString().matches("\\.rotation-[0-9]+")).toList();
        }
    }

    private static FileChannel writer(Path directory) throws IOException {
        return FileChannel.open(directory.resolve(".history.lock"), CREATE, WRITE, NOFOLLOW_LINKS);
    }

    private static Archive open(Path directory) throws IOException {
        // Clean archives remain readable on read-only media.
        if (rotations(directory).isEmpty()) return inspect(directory);
        try (var channel = writer(directory); var lock = channel.tryLock()) {
            require(lock != null);
            recover(directory, ignored -> {});
            return inspect(directory);
        }
    }

    private static void recover(Path directory, Consumer<Step> step) throws IOException {
        var rotations = rotations(directory);
        if (rotations.isEmpty()) return;
        require(rotations.size() == 1);
        var staging = rotations.getFirst();
        require(Files.isDirectory(staging, NOFOLLOW_LINKS));
        var pending = staging.resolve("new.json");
        var manifest = staging.resolve(MANIFEST);
        try (var files = Files.list(staging)) {
            for (var file : files.toList()) {
                require(Files.isRegularFile(file, NOFOLLOW_LINKS));
                require(file.equals(pending) || file.equals(manifest) || file.getFileName().toString().matches(REPORT));
            }
        }
        var active = entries(directory);
        var moved = entries(staging);
        boolean linked = false;
        if (!Files.notExists(pending, NOFOLLOW_LINKS)) {
            for (var path : active) {
                require(Files.isRegularFile(path, NOFOLLOW_LINKS));
                if (Files.isSameFile(path, pending)) {
                    require(path.equals(active.getLast()));
                    linked = true;
                }
            }
        }
        if (!linked) {
            // Interrupted preparation or final cleanup. No archived entry may be stranded.
            require(moved.isEmpty());
            inspect(directory);
        } else if (!Files.notExists(manifest, NOFOLLOW_LINKS)) {
            // The new checksum has not been published. Verify the entire old view before moving anything.
            var previous = new ArrayList<>(moved);
            previous.addAll(active.subList(0, active.size() - 1));
            var old = inspect(directory, previous);
            var target = active.getLast();
            long next = previous.isEmpty() ? 1 : old.entries.getLast().number() + 1;
            require(target.getFileName().toString().equals(String.format(Locale.ROOT, "report-%010d.json", next)));
            require(moved.isEmpty() || old.verified);
            // Restore in reverse order so a second crash still leaves a contiguous staged prefix.
            for (var path : moved.reversed()) {
                var destination = directory.resolve(path.getFileName());
                require(Files.notExists(destination, NOFOLLOW_LINKS));
                Files.move(path, destination, ATOMIC_MOVE);
                step.accept(Step.RESTORED);
            }
            Files.delete(target);
            step.accept(Step.UNLINKED);
        } else {
            // Successful manifest replacement is the commit point. Never resurrect expired reports.
            var current = inspect(directory, active);
            require(current.verified);
            var first = current.entries.getFirst();
            long expected = first.number() - moved.size();
            for (var path : moved) {
                var snapshot = read(path);
                require(snapshot.host == first.snapshot.host && snapshot.recordedAt != null);
                require(expected > 0 && path.getFileName().toString()
                        .equals(String.format(Locale.ROOT, "report-%010d.json", expected++)));
            }
            for (var path : moved) {
                Files.delete(path);
                step.accept(Step.CLEANED);
            }
        }
        Files.deleteIfExists(manifest);
        Files.deleteIfExists(pending);
        Files.delete(staging);
    }

    static void append(Path directory, JsonObject report, int keep) throws IOException {
        append(directory, report, keep, ignored -> {});
    }

    static void append(Path directory, JsonObject report, int keep, Consumer<Step> step) throws IOException {
        require(keep > 0);
        Files.createDirectories(directory);
        require(Files.isDirectory(directory, NOFOLLOW_LINKS));
        try (var channel = writer(directory); var lock = channel.tryLock()) {
            require(lock != null);
            recover(directory, step);
            var archive = inspect(directory);
            var records = new ArrayList<>(archive.entries);
            long next = 1;
            if (!records.isEmpty()) {
                require(records.getLast().snapshot.host.name().equals(report.get("host").getAsString()));
                require(archive.verified || keep == Integer.MAX_VALUE);
                next = records.getLast().number() + 1;
            }
            require(next <= 9999999999L);
            var target = directory.resolve(String.format(Locale.ROOT, "report-%010d.json", next));
            var saved = report.deepCopy();
            saved.addProperty("recordedAt", Instant.now().toString());
            saved.addProperty("archiveVersion", 1);
            var content = saved.toString().getBytes(StandardCharsets.UTF_8);
            records.add(new Entry(target, parse(content), sha256().digest(content)));
            int split = Math.max(0, records.size() - keep);
            publish(directory, target, content, records.subList(0, split), checksum(records.subList(split, records.size())), step);
        }
    }

    private static void publish(Path directory, Path target, byte[] content, List<Entry> expired,
                                byte[] checksum, Consumer<Step> step) throws IOException {
        var staging = Files.createTempDirectory(directory, ".rotation-");
        var pending = staging.resolve("new.json");
        var manifest = staging.resolve(MANIFEST);
        try {
            Files.write(pending, content);
            Files.write(manifest, checksum);
            step.accept(Step.PREPARED);
            Files.createLink(target, pending);
            step.accept(Step.LINKED);
            for (var entry : expired) {
                require(MessageDigest.isEqual(entry.hash, sha256().digest(bytes(entry.path))));
                Files.move(entry.path, staging.resolve(entry.path.getFileName()), ATOMIC_MOVE);
                step.accept(Step.MOVED);
            }
            Files.move(manifest, directory.resolve(MANIFEST), ATOMIC_MOVE, REPLACE_EXISTING);
            step.accept(Step.COMMITTED);
        } catch (IOException | RuntimeException failure) {
            try {
                recover(directory, ignored -> {});
            } catch (IOException | RuntimeException recovery) {
                failure.addSuppressed(recovery);
            }
            throw failure;
        }
        for (var entry : expired) {
            Files.delete(staging.resolve(entry.path.getFileName()));
            step.accept(Step.CLEANED);
        }
        Files.delete(pending);
        Files.delete(staging);
    }

    static JsonObject list(Path directory) throws IOException {
        var rows = new JsonArray();
        Snapshot baseline = null;
        String baselineFile = null;
        Host host = null;
        boolean valid = false;
        var archive = open(directory);
        for (var entry : archive.entries) {
            var file = entry.path;
            var current = entry.snapshot;
            host = current.host;
            var row = difference(baseline, current);
            String name = file.getFileName().toString();
            row.addProperty("file", name);
            if (baselineFile != null) row.addProperty("baselineFile", baselineFile);
            row.addProperty("valid", current.valid);
            rows.add(row);
            valid = current.valid && !row.get("trend").getAsString().equals("unknown");
            if (current.counts != null) {
                baseline = current;
                baselineFile = name;
            }
        }
        var result = new JsonObject();
        result.addProperty("command", "history");
        if (host != null) result.addProperty("host", host.name());
        result.addProperty("verified", archive.verified);
        result.add("reports", rows);
        result.addProperty("valid", valid);
        return result;
    }
}
