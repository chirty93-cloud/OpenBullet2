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

    @Test void savesOnlyWebPreferencesAndCreatesRollback() throws Exception {
        Files.writeString(file, """
                {"CustomizationSettings":{"BackgroundMain":"#345"},"Other":"preserved"}
                """);
        Files.writeString(Files.createDirectory(themes).resolve("Light.css"), "");
        model.save(model.load(), "Light", true);
        assertTrue(model.load().desktop().wordWrap());
        assertEquals("Light", model.load().theme());
        assertEquals("#345", model.load().desktop().colors().get("BackgroundMain"));
        assertEquals("preserved", JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("Other").getAsString());
        assertTrue(Files.isRegularFile(root.resolve("CustomizationSettings.web.bak.json")));
    }

    @Test void rejectsStaleEditsAndRemovedThemes() throws Exception {
        var ui = model.load();
        assertThrows(IOException.class, () -> model.save(ui, "Missing", true));
        Files.writeString(file, "{\"CustomizationSettings\":{\"Theme\":\"New\"}}");
        assertThrows(IOException.class, () -> model.save(ui, "Default", true));
        assertEquals("New", model.load().theme());
    }

    @Test void invalidDocumentRemainsUntouched() throws Exception {
        Files.writeString(file, "{");
        assertThrows(IllegalArgumentException.class, model::load);
        assertEquals("{", Files.readString(file));
    }
}
