package org.openbullet.desktop;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openbullet.settings.ThemeStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AppearanceTest {
    @TempDir Path root;
    Appearance model;
    Path file;
    Path themes;

    @BeforeEach void setup() {
        model = new Appearance(root);
        file = root.resolve("OpenBulletSettings.json");
        themes = root.resolve("Themes");
    }

    @Test void defaultsNeedNoDatabaseOrDirectory() throws Exception {
        var ui = model.load();
        assertTrue(model.names().isEmpty());
        assertEquals(ThemeStore.Selection.MISSING, model.selection(ui));
        assertEquals(18, model.palette(ui, null).colors().size());
        try (var files = Files.list(root)) { assertEquals(0, files.count()); }
    }

    @Test void mapsWpfAlphaAndFallsBackForInvalidColors() throws Exception {
        Files.writeString(file, """
                {"CustomizationSettings":{"BackgroundMain":"#80112233","BackgroundInput":"#8ABC",
                "DangerButton":"url(private)"}}
                """);
        var palette = model.palette(model.load(), null);
        assertEquals("#11223380", palette.colors().get("BackgroundMain"));
        assertEquals("#AABBCC88", palette.colors().get("BackgroundInput"));
        assertEquals(List.of("DangerButton"), palette.invalid());
        assertEquals("#693838FF", palette.colors().get("DangerButton"));
    }

    @Test void cssIsLimitedToRecognizedHexValues() throws Exception {
        Files.createDirectory(themes);
        Files.writeString(themes.resolve("Łąka.css"), """
                @import "ignored.css";
                :root { --primary-color:#123; --background-main: #abcDEF;
                /* --danger-button:#111; */ --unknown:#555; --text-color:url(private); }
                """);
        assertEquals(List.of("Łąka"), model.names());
        var palette = model.palette(model.load(), "Łąka");
        assertEquals(2, palette.overrides());
        assertEquals("#ABCDEFFF", palette.colors().get("BackgroundMain"));
        assertEquals("#112233FF", palette.colors().get("PrimaryButton"));
        assertEquals("#693838FF", palette.colors().get("DangerButton"));
        assertFalse(Files.exists(file));
    }

    @Test void savesDesktopPreferencesAndCreatesRollback() throws Exception {
        Files.writeString(file, """
                {"CustomizationSettings":{"BackgroundMain":"#345"},"Other":"preserved"}
                """);
        Files.writeString(Files.createDirectory(themes).resolve("Light.css"), "");
        model.save(model.load(), "Light", true, java.util.Map.of());
        assertTrue(model.load().desktop().wordWrap());
        assertEquals("Light", model.load().theme());
        assertEquals("#345", model.load().desktop().colors().get("BackgroundMain"));
        assertEquals("preserved", JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("Other").getAsString());
        assertTrue(Files.isRegularFile(root.resolve("CustomizationSettings.desktop.bak.json")));
    }

    @Test void rejectsStaleEditsAndRemovedThemes() throws Exception {
        var ui = model.load();
        assertThrows(IOException.class, () -> model.save(ui, "Missing", true, java.util.Map.of()));
        Files.writeString(file, "{\"CustomizationSettings\":{\"Theme\":\"New\"}}");
        assertThrows(IOException.class, () -> model.save(ui, "Default", true, java.util.Map.of()));
        assertEquals("New", model.load().theme());
    }

    @Test void invalidDocumentRemainsUntouched() throws Exception {
        Files.writeString(file, "{");
        assertThrows(IllegalArgumentException.class, model::load);
        assertEquals("{", Files.readString(file));
    }

    @Test void colorsRoundTripThroughCssAndWpfWithoutLeakingToWeb() throws Exception {
        var colors = new java.util.TreeMap<>(model.palette(model.load(), null).colors());
        colors.put("BackgroundMain", "#11223380");
        var target = root.resolve("Ocean.css");
        Appearance.exportTheme(target, colors);
        assertThrows(IOException.class, () -> Appearance.exportTheme(target, colors));
        assertEquals("Ocean", model.importTheme(target));
        assertEquals(colors, model.palette(model.load(), "Ocean").colors());
        assertThrows(IOException.class, () -> model.importTheme(target));
        model.save(model.load(), "Ocean", true, colors);
        assertEquals("#80112233", model.load().desktop().colors().get("BackgroundMain"));
        assertFalse(model.load().customizationWebJson().contains("112233"));
        assertEquals("Default", model.service().savedDesktop().theme());
    }

    @Test void importsOnlyRecognizedDeclarations() throws Exception {
        var path = Files.writeString(root.resolve("Safe.css"),
                "@import 'private'; :root { --primary-color:#abc; --unknown:#333; background:url(private); }");
        model.importTheme(path);
        assertEquals(":root {\n  --primary-button: #AABBCCFF;\n}\n", Files.readString(themes.resolve("Safe.css")));
        Files.writeString(path, "body { color:red }");
        assertThrows(IOException.class, () -> model.importTheme(path));
        Files.writeString(path, " ".repeat(262145));
        assertThrows(IOException.class, () -> model.importTheme(path));
        assertFalse(Files.exists(file));
    }

    @Test void rejectsInvalidEditsAndDamagedBackups() throws Exception {
        var service = model.service();
        var before = model.load().desktop();
        for (var patch : List.of(java.util.Map.of("Theme", "#FF112233"),
                java.util.Map.of("BackgroundMain", "url(private)"))) {
            assertThrows(IllegalArgumentException.class, () -> service.updateDesktop(before, "Default", true, patch));
        }
        assertFalse(Files.exists(file));
        Files.writeString(root.resolve("CustomizationSettings.desktop.bak.json"), "{}");
        assertThrows(IllegalArgumentException.class, service::savedDesktop);
        Files.writeString(root.resolve("LocalPreferences.bak.json"), "{}");
        assertThrows(IllegalArgumentException.class, service::savedPreferences);
        assertFalse(Files.exists(file));
    }
}
