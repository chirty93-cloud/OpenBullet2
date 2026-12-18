package org.openbullet.settings;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SettingsMigrationTest {
    @ParameterizedTest
    @CsvFileSource(resources = "/safe-settings.tsv", delimiter = '\t', quoteCharacter = '\'')
    void matchesWebViews(String document, String limited, String appearance, @TempDir Path directory) throws IOException {
        var plan = SettingsMigration.prepare(document);
        assertViews(plan, limited, appearance);
        var file = directory.resolve("settings.json");
        plan.publish(file);
        assertViews(SettingsMigration.prepare(Files.readString(file)), limited, appearance);
    }

    private static void assertViews(SettingsMigration plan, String limited, String appearance) {
        assertEquals(JsonParser.parseString(limited), JsonParser.parseString(plan.limitedWebJson()));
        assertEquals(JsonParser.parseString(appearance), JsonParser.parseString(plan.customizationWebJson()));
        var ui = plan.uiSettings();
        assertEquals(plan.limitedWebJson(), ui.limitedWebJson());
        assertEquals(plan.customizationWebJson(), ui.customizationWebJson());
        assertFalse(plan.limitedWebJson().contains("local-only"));
        assertFalse(plan.customizationWebJson().contains("local-only"));
    }

    @ParameterizedTest
    @CsvFileSource(resources = "/local-preferences.tsv", delimiter = '\t', quoteCharacter = '\'')
    void matchesLocalCorePreferences(String input, String expected, @TempDir Path directory) throws IOException {
        var plan = SettingsMigration.prepare("{\"GeneralSettings\":" + input + "}");
        var fields = JsonParser.parseString(expected).getAsJsonObject();
        var preferences = plan.localPreferences();
        assertEquals(fields.get("Culture").getAsString(), preferences.culture());
        assertEquals(fields.get("WarnConfigNotSaved").getAsBoolean(), preferences.warnConfigNotSaved());
        assertEquals(fields.get("WarnDangerousConfig").getAsBoolean(), preferences.warnDangerousConfig());

        var file = directory.resolve("local.json");
        plan.publish(file);
        String published = Files.readString(file);
        var general = JsonParser.parseString(published).getAsJsonObject().getAsJsonObject("GeneralSettings");
        fields.entrySet().forEach(entry -> assertEquals(entry.getValue(), general.get(entry.getKey())));
        assertEquals(preferences, SettingsMigration.prepare(published).localPreferences());

        var defaults = SettingsMigration.prepare("{\"CustomizationSettings\":{}}");
        assertEquals(new SettingsMigration.LocalPreferences("en", true, true), defaults.localPreferences());
        assertEquals(defaults.customizationWebJson(), plan.customizationWebJson());
        assertEquals(defaults.limitedWebJson(), plan.limitedWebJson());
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"Culture\":null", "\"Culture\":42", "\"Culture\":false",
            "\"Culture\":\"en\",\"culture\":\"pl\"", "\"warnConfigNotSaved\":false",
            "\"WarnConfigNotSaved\":1", "\"WarnConfigNotSaved\":null",
            "\"WarnDangerousConfig\":\"false\"", "\"WarnDangerousConfig\":{}",
            "\"warndangerousconfig\":true"})
    void rejectsInvalidLocalPreferences(String fields) {
        assertThrows(IllegalArgumentException.class,
                () -> SettingsMigration.prepare("{\"GeneralSettings\":{" + fields + "}}"));
    }

    @Test
    void preservesPrivateLocalFieldsAndOnlyProjectsExplicitWebFields(@TempDir Path directory) throws IOException {
        var plan = SettingsMigration.prepare("""
                {"GeneralSettings":{"Culture":"pl","Private":"local"},
                 "CustomizationSettings":{"Theme":"Łąka","BackgroundImagePath":"private.png","WordWrap":true},
                 "Other":{"nested":[null,42]}}
                """);
        assertEquals(JsonParser.parseString("""
                {"theme":"Łąka","monacoTheme":"vs-dark","wordWrap":true,"playSoundOnHit":false}
                """), JsonParser.parseString(plan.customizationWebJson()));
        assertEquals(JsonParser.parseString("""
                {"generalSettings":{"configSectionOnLoad":"stacker","defaultJobDisplayMode":"standard",
                 "jobManagerUpdateInterval":1000},"customizationSettings":{"wordWrap":true,"playSoundOnHit":false}}
                """), JsonParser.parseString(plan.limitedWebJson()));

        Path result = directory.resolve("new.json");
        plan.publish(result);
        var root = JsonParser.parseString(Files.readString(result)).getAsJsonObject();
        assertEquals(JsonParser.parseString("""
                {"Culture":"pl","Private":"local","ConfigSectionOnLoad":2,
                 "DefaultJobDisplayMode":0,"JobManagerUpdateInterval":1000,
                 "WarnConfigNotSaved":true,"WarnDangerousConfig":true,"UpdateChannel":0}
                """), root.get("GeneralSettings"));
        assertEquals(JsonParser.parseString("{\"nested\":[null,42]}"), root.get("Other"));
        assertEquals("private.png", root.getAsJsonObject("CustomizationSettings").get("BackgroundImagePath").getAsString());
        assertEquals(24, root.getAsJsonObject("CustomizationSettings").size());
        Path second = directory.resolve("second.json");
        SettingsMigration.prepare(Files.readString(result)).publish(second);
        assertEquals(-1L, Files.mismatch(result, second));
    }

    @Test
    void neverReplacesExistingFile(@TempDir Path directory) throws IOException {
        Path original = directory.resolve("OpenBulletSettings.json");
        Files.writeString(original, "{\"GeneralSettings\":{}}");
        var plan = SettingsMigration.prepare(Files.readString(original));
        assertThrows(FileAlreadyExistsException.class, () -> plan.publish(original));
        assertEquals("{\"GeneralSettings\":{}}", Files.readString(original));
        try (var files = Files.list(directory)) {
            assertEquals(1, files.count());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"GeneralSettings\":null}",
            "{\"GeneralSettings\":{\"DefaultJobDisplayMode\":2}}",
            "{\"GeneralSettings\":{\"ConfigSectionOnLoad\":-1}}",
            "{\"GeneralSettings\":{\"JobManagerUpdateInterval\":2.5}}",
            "{\"GeneralSettings\":{\"JobManagerUpdateInterval\":2147483648}}",
            "{\"GeneralSettings\":{\"configSectionOnLoad\":0}}",
            "{\"GeneralSettings\":{\"DefaultJobDisplayMode\":\"standard\"}}"})
    void rejectsAmbiguousOrUnsupportedInputs(String document) {
        assertThrows(IllegalArgumentException.class, () -> SettingsMigration.prepare(document));
    }
}
