package org.openbullet.scenarios;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.openbullet.simulation.ControlScenario;
import org.openbullet.simulation.ControlScenario.*;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Closed, versioned JSON contract for synthetic health observations. */
public final class ScenarioJson {
    public static final int VERSION = 2;
    public static final int MAX_READINGS = 4096;
    private static final Pattern SECONDS = Pattern.compile("(?:0|[1-9][0-9]{0,18})(?:[.][0-9]{1,9})?");
    private static final Set<String> ROOT = Set.of("schemaVersion", "control", "horizonSeconds",
            "allowedInterruptionSeconds", "readings");
    private static final Set<String> READING = Set.of("offsetSeconds", "health");

    private ScenarioJson() {}

    public record Document(int version, ControlScenario scenario) {}

    public static final class UnsupportedVersion extends IOException {
        private UnsupportedVersion() { super("Unsupported scenario schema version"); }
    }

    public static Duration seconds(String text) {
        if (!SECONDS.matcher(text).matches()) throw new IllegalArgumentException("Invalid seconds");
        var value = new BigDecimal(text);
        if (value.compareTo(BigDecimal.valueOf(Long.MAX_VALUE).add(BigDecimal.ONE)) >= 0)
            throw new IllegalArgumentException("Seconds overflow");
        return Duration.ofSeconds(value.longValue(), value.remainder(BigDecimal.ONE).movePointRight(9).intValueExact());
    }

    public static String seconds(Duration duration) {
        return BigDecimal.valueOf(duration.getSeconds()).add(BigDecimal.valueOf(duration.getNano(), 9))
                .stripTrailingZeros().toPlainString();
    }

    public static String encode(ControlScenario scenario) {
        if (scenario.readings().size() > MAX_READINGS) throw new IllegalArgumentException("Too many readings");
        var json = new JsonObject();
        json.addProperty("schemaVersion", VERSION);
        json.addProperty("control", scenario.control().name());
        json.addProperty("horizonSeconds", seconds(scenario.horizon()));
        json.addProperty("allowedInterruptionSeconds", seconds(scenario.allowedInterruption()));
        var rows = new JsonArray();
        for (var reading : scenario.readings()) {
            var row = new JsonObject();
            row.addProperty("offsetSeconds", seconds(reading.offset()));
            row.addProperty("health", reading.health().name());
            rows.add(row);
        }
        json.add("readings", rows);
        return new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n";
    }

    public static Document decode(String source) throws IOException {
        try (var reader = new JsonReader(new StringReader(source))) {
            reader.setStrictness(Strictness.STRICT);
            var root = object(reader, ROOT);
            require(reader.peek() == JsonToken.END_DOCUMENT);
            var version = root.getAsJsonPrimitive("schemaVersion");
            require(version.isNumber() && version.getAsString().matches("0|[1-9][0-9]*"));
            int schema = switch (version.getAsString()) {
                case "1" -> 1;
                case "2" -> VERSION;
                default -> throw new UnsupportedVersion();
            };
            var readings = new ArrayList<Reading>();
            for (var element : root.getAsJsonArray("readings")) {
                var row = element.getAsJsonObject();
                readings.add(new Reading(time(row, "offsetSeconds", schema), Health.valueOf(row.get("health").getAsString())));
            }
            return new Document(schema, new ControlScenario(Control.valueOf(root.get("control").getAsString()),
                    time(root, "horizonSeconds", schema), time(root, "allowedInterruptionSeconds", schema), readings));
        } catch (IllegalStateException | IllegalArgumentException | ArithmeticException invalid) {
            throw new IOException("Invalid scenario", invalid);
        }
    }

    private static Duration time(JsonObject object, String key, int schema) throws IOException {
        var field = object.getAsJsonPrimitive(key);
        String value = field.getAsString();
        require(schema == 1 ? field.isNumber() && value.matches("0|[1-9][0-9]{0,18}") : field.isString());
        return seconds(value);
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Invalid scenario schema");
    }

    // Read each member exactly once. No arbitrary nested objects or duplicate keys.
    private static JsonObject object(JsonReader reader, Set<String> fields) throws IOException {
        var remaining = new HashSet<>(fields);
        var result = new JsonObject();
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            require(remaining.remove(name));
            if (name.equals("readings")) {
                var array = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) {
                    require(array.size() < MAX_READINGS);
                    array.add(object(reader, READING));
                }
                reader.endArray();
                result.add(name, array);
            } else if (reader.peek() == JsonToken.STRING) {
                result.addProperty(name, reader.nextString());
            } else {
                require(reader.peek() == JsonToken.NUMBER);
                String number = reader.nextString();
                require(number.matches("0|[1-9][0-9]{0,18}"));
                result.addProperty(name, Long.parseLong(number));
            }
        }
        reader.endObject();
        require(remaining.isEmpty());
        return result;
    }
}
