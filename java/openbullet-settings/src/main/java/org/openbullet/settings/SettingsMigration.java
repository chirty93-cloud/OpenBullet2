package org.openbullet.settings;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Import the UI fields of the Core JSON model and project the two Web contracts. */
public final class SettingsMigration {
    private static final List<String> SECTIONS = List.of(
            "metadata", "readme", "stacker", "loliCode", "settings", "cSharpCode", "loliScript");
    private static final List<String> MODES = List.of("standard", "detailed");

    /** Local Core fields excluded from both Web views. */
    public record LocalPreferences(String culture, boolean warnConfigNotSaved, boolean warnDangerousConfig,
                                   int updateChannelCode) {
        public LocalPreferences(String culture, boolean warnConfigNotSaved, boolean warnDangerousConfig) {
            this(culture, warnConfigNotSaved, warnDangerousConfig, 0);
        }

        public UpdateChannel updateChannel() {
            return UpdateChannel.fromCode(updateChannelCode);
        }
    }

    private final transient LocalPreferences preferences;
    private final transient String local;
    private final transient CustomizationSettings appearance;
    private final String limited;

    private SettingsMigration(String document) {
        var root = CustomizationSettings.object(document);
        if (!root.has("GeneralSettings") && !root.has("CustomizationSettings")) {
            throw new IllegalArgumentException("Expected a Core settings document");
        }
        var general = generalSection(root);
        preferences = readPreferences(general);
        var web = new JsonObject();
        web.addProperty("configSectionOnLoad", option(general, "ConfigSectionOnLoad", 2, SECTIONS));
        web.addProperty("defaultJobDisplayMode", option(general, "DefaultJobDisplayMode", 0, MODES));
        web.addProperty("jobManagerUpdateInterval", integer(general, "JobManagerUpdateInterval", 1000));

        // Preserve the full local document, including fields outside the supported UI models.
        local = CustomizationSettings.updateDocument(root.toString(), "{}");
        appearance = CustomizationSettings.fromDocument(local);
        var safe = new JsonObject();
        safe.add("generalSettings", web);
        safe.add("customizationSettings", CustomizationSettings.object(appearance.limitedWebJson()));
        limited = safe.toString();
    }

    static JsonObject generalSection(JsonObject root) {
        rejectAliases(root, "GeneralSettings");
        if (!root.has("GeneralSettings")) root.add("GeneralSettings", new JsonObject());
        if (!root.get("GeneralSettings").isJsonObject()) throw new IllegalArgumentException("Invalid GeneralSettings");
        return root.getAsJsonObject("GeneralSettings");
    }

    /** Validate and supply the local defaults on the given section. */
    static LocalPreferences readPreferences(JsonObject general) {
        return new LocalPreferences(
                primitive(general, "Culture", new JsonPrimitive("en")).getAsString(),
                primitive(general, "WarnConfigNotSaved", new JsonPrimitive(true)).getAsBoolean(),
                primitive(general, "WarnDangerousConfig", new JsonPrimitive(true)).getAsBoolean(),
                integer(general, "UpdateChannel", 0));
    }

    private static void rejectAliases(JsonObject object, String field) {
        for (String key : object.keySet()) {
            if (!key.equals(field) && key.equalsIgnoreCase(field)) {
                throw new IllegalArgumentException("Invalid field casing: " + key);
            }
        }
    }

    private static JsonPrimitive primitive(JsonObject object, String key, JsonPrimitive fallback) {
        rejectAliases(object, key);
        if (!object.has(key)) object.add(key, fallback);
        var value = object.get(key);
        if (!value.isJsonPrimitive()
                || value.getAsJsonPrimitive().isString() != fallback.isString()
                || value.getAsJsonPrimitive().isBoolean() != fallback.isBoolean()) {
            throw new IllegalArgumentException("Invalid field type: " + key);
        }
        return value.getAsJsonPrimitive();
    }

    private static int integer(JsonObject object, String key, int fallback) {
        var value = primitive(object, key, new JsonPrimitive(fallback));
        try {
            return value.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("Expected a 32-bit integer: " + key, ex);
        }
    }

    private static String option(JsonObject object, String key, int fallback, List<String> names) {
        int index = integer(object, key, fallback);
        if (index < 0 || index >= names.size()) throw new IllegalArgumentException("Unknown option: " + key);
        return names.get(index);
    }

    /** Preview without touching the filesystem. */
    public static SettingsMigration prepare(String document) {
        return new SettingsMigration(document);
    }

    /** Write a new local file in an existing private directory. Never replace the source. */
    public void publish(Path destination) throws IOException {
        synchronized (SettingsFiles.LOCK) {
            try (var pending = new SettingsFiles.PendingFile(destination.toAbsolutePath(), local)) {
                pending.publishNew();
            }
        }
    }

    /** Project only recognized UI fields without retaining the source document. */
    public UiSettings uiSettings() {
        return new UiSettings(preferences, appearance, limited);
    }

    public LocalPreferences localPreferences() {
        return preferences;
    }

    /** Local theme name after applying the Core defaults. */
    public String theme() {
        return appearance.theme();
    }

    /** Only the four appearance fields of OBCustomizationSettingsDto. */
    public String customizationWebJson() {
        return appearance.webJson();
    }

    /** Only the five preferences of SafeOpenBulletSettingsDto. */
    public String limitedWebJson() {
        return limited;
    }
}
