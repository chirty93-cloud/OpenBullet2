package org.openbullet.settings;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ThemeStoreTest {
    @TempDir Path root;
    Path source;
    ThemeStore store;

    @BeforeEach void prepare() throws IOException {
        source = Files.createDirectory(root.resolve("Themes"));
        store = new ThemeStore(source);
    }

    @Test void matchesSortedDotNetThemeDtos() throws IOException {
        for (String name : List.of("Noc.2", "Łąka", "Default")) {
            store.save(name, new byte[]{0, -1, 42});
            assertArrayEquals(new byte[]{0, -1, 42}, store.read(name));
        }
        Files.createFile(source.resolve("ignore.CSS"));
        Files.createFile(source.resolve("private.json"));
        Files.createFile(Files.createDirectory(source.resolve("nested")).resolve("nested.css"));
        assertEquals(JsonParser.parseString("""
                [{"name":"Default"},{"name":"Noc.2"},{"name":"Łąka"}]
                """), JsonParser.parseString(store.webJson()));
    }

    @Test void resolvesSelectionAndCopiesOriginalBytes() throws IOException {
        var settings = CustomizationSettings.fromDocument("""
                {"CustomizationSettings":{"Theme":"Łąka"}}
                """);
        var defaults = CustomizationSettings.fromDocument("{}");
        assertArrayEquals(new byte[0], store.selected(defaults));
        store.save("Default", new byte[]{1});
        store.save("Łąka", new byte[]{2, 3});
        store.save("Łąka", new byte[]{4});
        Files.writeString(source.resolve("other.txt"), "private");
        var copy = store.copyTo(root.resolve("copy"));
        assertEquals(store.names(), copy.names());
        assertArrayEquals(new byte[]{1}, copy.selected(defaults));
        assertArrayEquals(new byte[]{4}, copy.selected(settings));
        assertFalse(Files.exists(root.resolve("copy/other.txt")));
        copy.save("Łąka", new byte[0]);
        assertArrayEquals(new byte[]{4}, store.selected(settings));
    }

    @Test void refusesExistingDestinationAndMissingSource() throws IOException {
        var existing = Files.createDirectory(root.resolve("existing"));
        var file = Files.writeString(existing.resolve("Default.css"), "keep");
        assertThrows(FileAlreadyExistsException.class, () -> store.copyTo(existing));
        assertEquals("keep", Files.readString(file));
        assertThrows(IOException.class, () -> new ThemeStore(root.resolve("missing")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", ".", "..", "../escape", "..\\escape", "/absolute",
            "C:stream", "test.css", "test.css.dark", "NUL", "con.txt", "a.", "trailing ", "a\nb"})
    void rejectsNonPortableNames(String name) {
        assertThrows(IllegalArgumentException.class, () -> store.save(name, new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> store.read(name));
    }

    @Test void rejectsCaseCollisionBeforeWriting() throws IOException {
        store.save("Noc", new byte[]{1});
        assertThrows(IOException.class, () -> store.save("noc", new byte[]{2}));
        assertArrayEquals(new byte[]{1}, store.read("Noc"));
    }

    @Test @EnabledOnOs(OS.LINUX)
    void refusesLinksAndAmbiguousSource() throws IOException {
        var outside = Files.writeString(root.resolve("outside"), "private");
        var link = Files.createSymbolicLink(source.resolve("link.css"), outside);
        assertThrows(IOException.class, () -> store.read("link"));
        assertThrows(IOException.class, () -> store.save("link", new byte[0]));
        assertThrows(IOException.class, () -> store.copyTo(root.resolve("copy")));
        assertFalse(Files.exists(root.resolve("copy")));
        assertEquals("private", Files.readString(outside));
        Files.delete(link);
        Files.createFile(source.resolve("Noc.css"));
        Files.createFile(source.resolve("noc.css"));
        assertThrows(IOException.class, store::names);
    }
}
