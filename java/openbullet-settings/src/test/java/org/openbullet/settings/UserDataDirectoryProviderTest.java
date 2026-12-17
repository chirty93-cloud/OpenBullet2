package org.openbullet.settings;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class UserDataDirectoryProviderTest {
    @TempDir Path work;

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t\n", "\u00a0\u0085\u3000"})
    void defaultsWithoutCreatingFiles(String value) {
        var options = new UserDataSettingsOptions(value);
        assertEquals(new UserDataSettingsOptions(), options);
        var paths = new UserDataDirectoryProvider(work, options);
        assertEquals(work.resolve("UserData"), paths.rootPath());
        assertEquals(paths.nativeDatabase(), paths.webDatabase("Data Source=UserData/OpenBullet.db;"));
        assertFalse(Files.exists(paths.rootPath()));
    }

    @Test
    void combinesSegmentsAndHonorsAbsolutePaths() {
        Path absolute = work.resolve("Dane Łódź");
        var paths = new UserDataDirectoryProvider(work.resolve("app"), new UserDataSettingsOptions(absolute.toString()));
        assertEquals(absolute, paths.getPath());
        assertEquals(absolute.resolve("Logs/log.txt"), paths.getPath("Logs", "log.txt"));
        assertEquals(work.resolve("other"), paths.getPath("Logs", work.toString(), "other"));
        assertEquals(absolute.resolve("test.db"), paths.webDatabase("data source = " + absolute.resolve("test.db")));
        assertFalse(Files.exists(absolute));
    }

    @Test
    void distinguishesFilesWithTheSameNameWithoutWritingEither() throws IOException {
        var paths = new UserDataDirectoryProvider(work, new UserDataSettingsOptions("Dane Łódź"));
        Path desktop = Files.createDirectory(work.resolve("Dane Łódź")).resolve("OpenBullet.db");
        Path web = Files.createDirectory(work.resolve("UserData")).resolve("OpenBullet.db");
        Files.writeString(desktop, "desktop");
        Files.writeString(web, "web");
        assertEquals(desktop, paths.nativeDatabase());
        assertEquals(web, paths.webDatabase("Data Source=UserData/OpenBullet.db;"));
        assertEquals("desktop", Files.readString(desktop));
        assertEquals("web", Files.readString(web));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"Data Source=  ;", "Data Source=:memory:", "Data Source=file:test.db",
            "Data Source=a;Data Source=b", "Data Source=a;Password=secret", "Data Source=|DataDirectory|/a",
            "Data Source=\"secret\"", "Data Source=invalid\u0000secret"})
    void rejectsUnsupportedConnectionsWithoutDisclosingValues(String value) {
        var paths = new UserDataDirectoryProvider(work, new UserDataSettingsOptions());
        var error = assertThrows(IllegalArgumentException.class, () -> paths.webDatabase(value));
        assertEquals("Expected a single SQLite file in DefaultConnection", error.getMessage());
        assertNull(error.getCause());
    }
}
