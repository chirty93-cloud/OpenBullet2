package org.openbullet.settings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Immutable appearance section of a local OpenBulletSettings.json document. */
public final class CustomizationSettings {
    private static final String SECTION = "CustomizationSettings";
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).serializeNulls().create();
    private static final JsonObject DEFAULTS = object("""
            {
              "Theme": "Default",
              "MonacoTheme": "vs-dark",
              "WordWrap": false,
              "BackgroundMain": "#222",
              "BackgroundInput": "#282828",
              "BackgroundSecondary": "#111",
              "ForegroundMain": "#DCDCDC",
              "ForegroundInput": "#DCDCDC",
              "ForegroundGood": "#ADFF2F",
              "ForegroundBad": "#FF6347",
              "ForegroundCustom": "#FF8C00",
              "ForegroundRetry": "#FFFF00",
              "ForegroundBanned": "#DDA0DD",
              "ForegroundToCheck": "#7FFFD4",
              "ForegroundMenuSelected": "#1E90FF",
              "SuccessButton": "#2f5738",
              "PrimaryButton": "#3b3a63",
              "WarningButton": "#7a552a",
              "DangerButton": "#693838",
              "ForegroundButton": "#DCDCDC",
              "BackgroundButton": "#282828",
              "BackgroundImagePath": "",
              "BackgroundOpacity": 100,
              "PlaySoundOnHit": false
            }
            """);
    private static final Map<String, String> WEB_FIELDS = Map.of(
            "theme", "Theme", "monacoTheme", "MonacoTheme",
            "wordWrap", "WordWrap", "playSoundOnHit", "PlaySoundOnHit");

    private final JsonObject values;

    private CustomizationSettings(JsonObject section) {
        values = DEFAULTS.deepCopy();
        for (var entry : section.entrySet()) {
            String key = entry.getKey();
            if (!DEFAULTS.has(key) && DEFAULTS.keySet().stream().anyMatch(key::equalsIgnoreCase)) {
                throw new IllegalArgumentException("Invalid field casing: " + key);
            }
            values.add(key, entry.getValue());
        }
        for (var entry : DEFAULTS.entrySet()) {
            String key = entry.getKey();
            var expected = entry.getValue().getAsJsonPrimitive();
            var actual = values.get(key);
            if (!actual.isJsonPrimitive()
                    || expected.isString() != actual.getAsJsonPrimitive().isString()
                    || expected.isBoolean() != actual.getAsJsonPrimitive().isBoolean()) {
                throw new IllegalArgumentException("Invalid field type: " + key);
            }
        }
        double opacity = values.get("BackgroundOpacity").getAsDouble();
        if (!Double.isFinite(opacity) || opacity < 0 || opacity > 100) {
            throw new IllegalArgumentException("BackgroundOpacity must be between 0 and 100");
        }
    }

    static JsonObject object(String json) {
        try {
            checkKeys(json);
            var result = JSON.fromJson(json, JsonObject.class);
            if (result == null) throw new IllegalArgumentException("Expected a JSON object");
            return result;
        } catch (JsonParseException | IOException ex) {
            throw new IllegalArgumentException("Expected a valid JSON object", ex);
        }
    }

    // Gson's tree parser otherwise silently replaces duplicate members, even in unrelated sections.
    private static void checkKeys(String json) throws IOException {
        var objects = new ArrayDeque<HashSet<String>>();
        try (var reader = JSON.newJsonReader(new StringReader(json))) {
            while (reader.peek() != JsonToken.END_DOCUMENT) {
                switch (reader.peek()) {
                    case BEGIN_OBJECT -> {
                        reader.beginObject();
                        objects.push(new HashSet<>());
                    }
                    case END_OBJECT -> {
                        reader.endObject();
                        objects.pop();
                    }
                    case BEGIN_ARRAY -> reader.beginArray();
                    case END_ARRAY -> reader.endArray();
                    case NAME -> {
                        if (!objects.element().add(reader.nextName())) {
                            throw new IllegalArgumentException("Duplicate JSON field");
                        }
                    }
                    default -> reader.skipValue();
                }
            }
        }
    }

    /** Reads only the local appearance section, supplying defaults for absent fields. */
    public static CustomizationSettings fromDocument(String document) {
        return new CustomizationSettings(sectionOf(object(document)));
    }

    private static JsonObject sectionOf(JsonObject root) {
        for (String key : root.keySet()) {
            if (SECTION.equalsIgnoreCase(key) && !SECTION.equals(key)) {
                throw new IllegalArgumentException("Invalid section casing: " + key);
            }
        }
        if (!root.has(SECTION)) return new JsonObject();
        if (!root.get(SECTION).isJsonObject()) throw new IllegalArgumentException("Invalid " + SECTION);
        return root.getAsJsonObject(SECTION);
    }

    public String theme() {
        return values.get("Theme").getAsString();
    }

    UiSettings.DesktopAppearance desktop() {
        var colors = new HashMap<String, String>();
        for (String key : List.of("BackgroundMain", "BackgroundInput", "BackgroundSecondary", "ForegroundMain",
                "ForegroundInput", "ForegroundGood", "ForegroundBad", "ForegroundCustom", "ForegroundRetry",
                "ForegroundBanned", "ForegroundToCheck", "ForegroundMenuSelected", "SuccessButton",
                "PrimaryButton", "WarningButton", "DangerButton", "ForegroundButton", "BackgroundButton")) {
            colors.put(key, values.get(key).getAsString());
        }
        return new UiSettings.DesktopAppearance(theme(), values.get("MonacoTheme").getAsString(),
                values.get("WordWrap").getAsBoolean(), values.get("PlaySoundOnHit").getAsBoolean(),
                values.get("BackgroundImagePath").getAsString(), values.get("BackgroundOpacity").getAsDouble(), colors);
    }

    /** Local use only. Includes desktop settings and unknown fields. */
    public String sectionJson() {
        return JSON.toJson(values);
    }

    /** Four properties in the web customization DTO. */
    public String webJson() {
        var result = new JsonObject();
        WEB_FIELDS.forEach((web, disk) -> result.add(web, values.get(disk)));
        return JSON.toJson(result);
    }

    /** Explicit allowlist for the restricted web DTO, independent of future web fields. */
    public String limitedWebJson() {
        var result = new JsonObject();
        result.add("playSoundOnHit", values.get("PlaySoundOnHit"));
        result.add("wordWrap", values.get("WordWrap"));
        return JSON.toJson(result);
    }

    /**
     * Applies a partial web edit to a local document. Returns the full local JSON,
     * which must never be used as a web response. No file is written.
     */
    public static String updateDocument(String document, String webPatch) {
        return apply(document, object(webPatch));
    }

    static String restoreDocument(String document, String backup) {
        var patch = object(backup);
        if (!patch.keySet().equals(WEB_FIELDS.keySet())) {
            throw new IllegalArgumentException("Expected a complete web appearance backup");
        }
        return apply(document, patch);
    }

    private static String apply(String document, JsonObject patch) {
        var root = object(document);
        var section = sectionOf(root);
        for (var entry : patch.entrySet()) {
            String key = WEB_FIELDS.get(entry.getKey());
            if (key == null) throw new IllegalArgumentException("Unknown web field: " + entry.getKey());
            section.add(key, entry.getValue());
        }
        root.add(SECTION, new CustomizationSettings(section).values);
        return JSON.toJson(root);
    }
}
