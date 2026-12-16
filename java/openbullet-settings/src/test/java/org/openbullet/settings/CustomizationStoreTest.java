package org.openbullet.settings;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class CustomizationStoreTest {
    @TempDir Path directory;

    private static final String THEME = """
            {"theme":"Łąka"}
            """;
    private static final String WRAP = """
            {"wordWrap":true}
            """;

    private Path document() {
        return directory.resolve("OpenBulletSettings.json");
    }

    private Path backup() {
        return directory.resolve("CustomizationSettings.web.bak.json");
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    @Test
    void createsDirectoryOnlyOnFirstChangeAndReloadsUtf8() throws IOException {
        var folder = directory.resolve("new");
        var store = new CustomizationStore(folder);
        var defaults = store.load();
        store.update("{}");
        assertFalse(Files.exists(folder));
        assertEquals("Łąka", parse(store.update(THEME).webJson()).get("theme").getAsString());
        var reopened = new CustomizationStore(folder);
        assertEquals("Łąka", parse(reopened.load().webJson()).get("theme").getAsString());
        assertEquals(defaults.webJson(), reopened.restore().webJson());
    }

    @Test
    void restoresOnlyTheWebFieldsAndKeepsLaterDesktopAndUnrelatedChanges() throws IOException {
        Files.writeString(document(), """
                {"Other":{"private":"local"},"CustomizationSettings":{"Theme":"First","BackgroundOpacity":27}}
                """);
        var store = new CustomizationStore(directory);
        var original = store.load();
        store.update(THEME);
        assertEquals(parse(original.webJson()), parse(Files.readString(backup())));

        var root = parse(Files.readString(document()));
        root.getAsJsonObject("Other").addProperty("revision", 2);
        root.getAsJsonObject("CustomizationSettings").addProperty("BackgroundOpacity", 52);
        Files.writeString(document(), root.toString());

        assertEquals(original.webJson(), store.restore().webJson());
        var restored = parse(Files.readString(document()));
        assertEquals(root.get("Other"), restored.get("Other"));
        assertEquals(52, restored.getAsJsonObject("CustomizationSettings").get("BackgroundOpacity").getAsInt());
        assertEquals(original.webJson(), store.restore().webJson());
    }

    @Test
    void rotatesOneGenerationAndIgnoresRepeatedOrInvalidEdits() throws IOException {
        var store = new CustomizationStore(directory);
        var first = store.update(THEME);
        store.update(WRAP);
        byte[] previous = Files.readAllBytes(backup());
        byte[] current = Files.readAllBytes(document());
        store.update(WRAP);
        assertThrows(IllegalArgumentException.class, () -> store.update("{\"theme\":false}"));
        assertArrayEquals(previous, Files.readAllBytes(backup()));
        assertArrayEquals(current, Files.readAllBytes(document()));
        assertEquals(first.webJson(), store.restore().webJson());
    }

    @Test
    void refusesMissingIncompleteOrInvalidBackup() throws IOException {
        var store = new CustomizationStore(directory);
        Files.writeString(document(), "{}");
        assertThrows(NoSuchFileException.class, store::restore);
        for (String invalid : new String[]{THEME, "broken", """
                {"theme":1,"monacoTheme":"vs","wordWrap":false,"playSoundOnHit":false}
                """}) {
            Files.writeString(backup(), invalid);
            assertThrows(IllegalArgumentException.class, store::restore);
            assertEquals("{}", Files.readString(document()));
        }
    }

    @Test
    void leavesMalformedOrAmbiguousDocumentsUntouched() throws IOException {
        var store = new CustomizationStore(directory);
        store.update(THEME);
        String previous = Files.readString(backup());
        for (String invalid : new String[]{"", "{", """
                {"Other":[{"key":1,"key":2}]}
                """, """
                {"CustomizationSettings":{"Theme":null}}
                """}) {
            Files.writeString(document(), invalid);
            assertThrows(IllegalArgumentException.class, () -> store.update(WRAP));
            assertThrows(IllegalArgumentException.class, store::restore);
            assertEquals(invalid, Files.readString(document()));
            assertEquals(previous, Files.readString(backup()));
        }
    }

    @Test
    void failedBackupReplacementLeavesOriginalAndRemovesTemporaryFile() throws IOException {
        Files.writeString(document(), "{}");
        Files.createDirectory(backup());
        Files.writeString(backup().resolve("occupied"), "keep");
        var store = new CustomizationStore(directory);
        assertThrows(IOException.class, () -> store.update(THEME));
        assertEquals("{}", Files.readString(document()));
        try (var paths = Files.list(directory)) {
            assertEquals(2, paths.count());
        }
    }

    @Test
    void independentInstancesDoNotLoseConcurrentEdits() throws Exception {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = pool.submit(() -> new CustomizationStore(directory).update(THEME));
            var b = pool.submit(() -> new CustomizationStore(directory.resolve(".")).update(WRAP));
            a.get();
            b.get();
        }
        var result = parse(new CustomizationStore(directory).load().webJson());
        assertEquals("Łąka", result.get("theme").getAsString());
        assertTrue(result.get("wordWrap").getAsBoolean());
    }

    @Test
    void malformedUnicodeCannotReplaceTheLastGoodBackup() throws IOException {
        var store = new CustomizationStore(directory);
        store.update(THEME);
        String previous = Files.readString(backup());
        String current = Files.readString(document());
        assertThrows(IllegalArgumentException.class,
                () -> store.update("{\"theme\":\"\\ud800\"}"));
        assertEquals(previous, Files.readString(backup()));
        assertEquals(current, Files.readString(document()));
    }

    @Test
    void canRestorePreferencesAfterTheDocumentIsRemoved() throws IOException {
        var store = new CustomizationStore(directory);
        var original = store.update(THEME);
        store.update(WRAP);
        Files.delete(document());
        assertEquals(original.webJson(), store.restore().webJson());
        assertEquals(original.webJson(), store.load().webJson());
    }
}
