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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** One directory per database and host. Never echo arbitrary report fields. */
final class ReportHistory {
    private static final int LIMIT = 16384;
    private ReportHistory() {}

    private record Snapshot(Host host, boolean valid, String config, String diagnose,
                            String integrity, Report counts, Instant recordedAt) {}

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

    private static Snapshot read(Path path) throws IOException {
        require(Files.isRegularFile(path, NOFOLLOW_LINKS));
        try (var input = Files.newInputStream(path, NOFOLLOW_LINKS)) {
            var bytes = input.readNBytes(LIMIT + 1);
            require(bytes.length <= LIMIT);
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
            return new Snapshot(host, valid, config, diagnose, integrity, counts(full),
                    data.containsKey("recordedAt") ? Instant.parse((String) data.get("recordedAt")) : null);
        }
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

    private static List<Path> entries(Path directory) throws IOException {
        require(Files.isDirectory(directory, NOFOLLOW_LINKS));
        try (var paths = Files.list(directory)) {
            return paths.filter(path -> path.getFileName().toString().matches("report-[0-9]{10}\\.json"))
                    .sorted().toList();
        }
    }

    static void append(Path directory, JsonObject report) throws IOException {
        Files.createDirectories(directory);
        var files = entries(directory);
        long next = 1;
        if (!files.isEmpty()) {
            var last = files.getLast();
            require(read(last).host.name().equals(report.get("host").getAsString()));
            next = Long.parseLong(last.getFileName().toString().substring(7, 17)) + 1;
        }
        require(next <= 9999999999L);
        var target = directory.resolve(String.format(Locale.ROOT, "report-%010d.json", next));
        var temp = Files.createTempFile(directory, ".report-", ".tmp");
        try {
            var saved = report.deepCopy();
            saved.addProperty("recordedAt", Instant.now().toString());
            Files.writeString(temp, saved.toString());
            // Publish only a complete file. Concurrent writers cannot replace an existing entry.
            Files.createLink(target, temp);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static JsonObject list(Path directory) throws IOException {
        var rows = new JsonArray();
        Snapshot baseline = null;
        String baselineFile = null;
        Host host = null;
        boolean valid = false;
        for (var file : entries(directory)) {
            var current = read(file);
            require(host == null || host == current.host);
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
        result.add("reports", rows);
        result.addProperty("valid", valid);
        return result;
    }
}
