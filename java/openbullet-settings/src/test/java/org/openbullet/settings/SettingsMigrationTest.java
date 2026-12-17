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
    void matchesDotNetSafeDto(String document, String expected) {
        var plan = SettingsMigration.prepare(document);
        assertEquals(JsonParser.parseString(expected), JsonParser.parseString(plan.limitedWebJson()));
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
                 "DefaultJobDisplayMode":0,"JobManagerUpdateInterval":1000}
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
