package org.openbullet.settings;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class CustomizationSettingsTest {
    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static JsonObject reference(int index) throws IOException {
        try (var stream = CustomizationSettingsTest.class.getResourceAsStream("/appearance.json")) {
            assertNotNull(stream);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonArray().get(index).getAsJsonObject();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void matchesDotNetDiskAndWebContracts(int index) throws IOException {
        var sample = reference(index);
        var document = new JsonObject();
        document.add("CustomizationSettings", sample.get("disk"));
        var model = CustomizationSettings.fromDocument(document.toString());
        assertEquals(sample.get("disk"), parse(model.sectionJson()));
        assertEquals(sample.get("web"), parse(model.webJson()));
        assertEquals(sample.get("limited"), parse(model.limitedWebJson()));
    }

    @Test
    void fillsAllDefaultsFromAnEmptyDocument() throws IOException {
        var defaults = parse(CustomizationSettings.fromDocument("{}").sectionJson());
        assertEquals(24, defaults.size());
        assertEquals(reference(0).get("disk"), defaults);
    }

    @Test
    void acceptsFullWebDtoAndKeepsDesktopSettings() throws IOException {
        var expected = reference(1);
        String result = CustomizationSettings.updateDocument("{}", expected.get("web").toString());
        var settings = CustomizationSettings.fromDocument(result);
        assertEquals(expected.get("web"), parse(settings.webJson()));
        assertEquals(expected.get("limited"), parse(settings.limitedWebJson()));
        assertEquals("", parse(settings.sectionJson()).get("BackgroundImagePath").getAsString());
    }

    @Test
    void partialEditPreservesUnknownAndUnrelatedDataAndIsIdempotent() {
        String original = """
                {"Other":{"unrelated":[null,42]},"CustomizationSettings":{
                    "Theme":"Łąka","BackgroundImagePath":"local.png","BackgroundOpacity":42.5,
                    "Future":{"a":null},"WordWrap":true}}
                """;
        String patch = """
                {"monacoTheme":"new"}
                """;
        String result = CustomizationSettings.updateDocument(original, patch);
        assertEquals(parse(original).get("Other"), parse(result).get("Other"));
        var before = parse(CustomizationSettings.fromDocument(original).sectionJson());
        before.addProperty("MonacoTheme", "new");
        assertEquals(before, parse(result).get("CustomizationSettings"));
        assertEquals(parse(result), parse(CustomizationSettings.updateDocument(result, patch)));
        var model = CustomizationSettings.fromDocument(result);
        assertEquals(parse("""
                {"wordWrap":true,"playSoundOnHit":false}
                """), parse(model.limitedWebJson()));
        assertEquals(parse("""
                {"theme":"Łąka","monacoTheme":"new","wordWrap":true,"playSoundOnHit":false}
                """), parse(model.webJson()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"backgroundImagePath\":\"x\"}", "{\"wordWrap\":\"true\"}",
            "{\"theme\":null}", "{\"Theme\":\"x\"}", "{\"playSoundOnHit\":1}", "{\"future\":{}}"})
    void rejectsUnsupportedWebEdits(String patch) {
        assertThrows(IllegalArgumentException.class, () -> CustomizationSettings.updateDocument("{}", patch));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{\"CustomizationSettings\":null}", "{\"customizationSettings\":{}}",
            "{\"CustomizationSettings\":{\"theme\":\"a\"}}",
            "{\"CustomizationSettings\":{\"BackgroundOpacity\":-1}}",
            "{\"CustomizationSettings\":{\"BackgroundOpacity\":101}}",
            "{\"CustomizationSettings\":{\"BackgroundOpacity\":1e999}}"})
    void rejectsInvalidLocalData(String json) {
        assertThrows(IllegalArgumentException.class, () -> CustomizationSettings.fromDocument(json));
    }

    @Test
    void rejectsNonstandardJson() {
        assertThrows(IllegalArgumentException.class, () -> CustomizationSettings.fromDocument("{unquoted:1}"));
    }
}
