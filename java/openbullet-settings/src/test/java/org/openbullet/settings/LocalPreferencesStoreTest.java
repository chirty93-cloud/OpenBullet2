package org.openbullet.settings;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openbullet.settings.SettingsMigration.LocalPreferences;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class LocalPreferencesStoreTest {
    @TempDir Path directory;
    private LocalPreferencesStore store;
    private Path document;
    private Path backup;
    private static final String POLISH = "{\"Culture\":\"pl-PL\"}";

    @BeforeEach void prepare() {
        store = new LocalPreferencesStore(directory);
        document = directory.resolve("OpenBulletSettings.json");
        backup = directory.resolve("LocalPreferences.bak.json");
    }

    @Test void defaultsAndNoOpDoNotCreateFiles() throws IOException {
        var missing = directory.resolve("new");
        var empty = new LocalPreferencesStore(missing);
        assertEquals(new LocalPreferences("en", true, true), empty.load());
        assertEquals(empty.load(), empty.update("{\"WarnDangerousConfig\":true}"));
        assertFalse(Files.exists(missing));
    }

    @Test void limitsBackupAndPreservesUnrelatedFields() throws IOException {
        Files.writeString(document, """
                {"GeneralSettings":{"Private":"local","WarnConfigNotSaved":false},"Other":[null,42]}
                """);
        var before = store.load();
        assertEquals(new LocalPreferences("pl-PL", false, true), store.update(POLISH));
        assertEquals(JsonParser.parseString("""
                {"GeneralSettings":{"Private":"local","WarnConfigNotSaved":false,"Culture":"pl-PL"},"Other":[null,42]}
                """), JsonParser.parseString(Files.readString(document)));
        String saved = Files.readString(backup);
        assertEquals(JsonParser.parseString("""
                {"Culture":"en","WarnConfigNotSaved":false,"WarnDangerousConfig":true,"UpdateChannel":0}
                """), JsonParser.parseString(saved));
        store.update(POLISH);
        var appearance = new CustomizationStore(directory);
        appearance.update("{\"theme\":\"Łąka\"}");
        assertEquals(before, store.restore());
        assertEquals(before, store.restore());
        assertEquals("Łąka", appearance.load().theme());
        assertEquals(saved, Files.readString(backup));
        assertEquals(before, SettingsMigration.prepare(Files.readString(document)).localPreferences());
    }

    @Test void restoresLastChangeAfterDocumentRemoval() throws IOException {
        var previous = store.update(POLISH);
        store.update("{\"WarnConfigNotSaved\":false,\"WarnDangerousConfig\":false}");
        assertEquals(new LocalPreferences("pl-PL", false, false), store.load());
        Files.delete(document);
        assertEquals(previous, store.restore());
        assertEquals(previous, store.load());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"culture\":\"pl\"}", "{\"Culture\":null}", "{\"Private\":1}",
            "{\"WarnConfigNotSaved\":0}", "{\"WarnDangerousConfig\":\"false\"}",
            "{\"Culture\":\"de\",\"Culture\":\"fr\"}"})
    void invalidEditLeavesBothFilesUnchanged(String patch) throws IOException {
        store.update(POLISH);
        var saved = Files.readAllBytes(backup);
        var current = Files.readAllBytes(document);
        assertThrows(IllegalArgumentException.class, () -> store.update(patch));
        assertArrayEquals(current, Files.readAllBytes(document));
        assertArrayEquals(saved, Files.readAllBytes(backup));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"Culture\":\"de\",\"WarnConfigNotSaved\":true,\"WarnDangerousConfig\":0}",
            "{\"Culture\":\"de\",\"WarnConfigNotSaved\":true,\"WarnDangerousConfig\":true,\"Extra\":1}"})
    void rejectsIncompleteOrInvalidBackup(String json) throws IOException {
        store.update(POLISH);
        Files.writeString(backup, json);
        assertThrows(IllegalArgumentException.class, store::restore);
        assertEquals("pl-PL", store.load().culture());
        assertEquals(json, Files.readString(backup));
    }

    @Test void refusesToOverwriteInvalidDocument() throws IOException {
        store.update(POLISH);
        String invalid = "{\"GeneralSettings\":{\"Culture\":42}}";
        Files.writeString(document, invalid);
        assertThrows(IllegalArgumentException.class, () -> store.update(POLISH));
        assertThrows(IllegalArgumentException.class, store::restore);
        assertEquals(invalid, Files.readString(document));
    }

    @Test void failedBackupCommitKeepsDocumentAndCleansTemporaryFiles() throws IOException {
        Files.writeString(document, "{}");
        Files.createDirectory(backup);
        Files.writeString(backup.resolve("occupied"), "keep");
        assertThrows(IOException.class, () -> store.update(POLISH));
        assertEquals("{}", Files.readString(document));
        try (var files = Files.list(directory)) {
            assertEquals(2, files.count());
        }
    }

    @Test void concurrentStoresKeepAllChanges() throws Exception {
        var appearance = new CustomizationStore(directory);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = pool.submit(() -> store.update(POLISH));
            var b = pool.submit(() -> new LocalPreferencesStore(directory).update("{\"WarnConfigNotSaved\":false}"));
            var c = pool.submit(() -> appearance.update("{\"theme\":\"Łąka\"}"));
            a.get();
            b.get();
            c.get();
        }
        assertEquals(new LocalPreferences("pl-PL", false, true), store.load());
        assertEquals("Łąka", appearance.load().theme());
    }
}
