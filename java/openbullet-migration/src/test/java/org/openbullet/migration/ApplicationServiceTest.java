package org.openbullet.migration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openbullet.database.DatabaseBackup;
import org.openbullet.database.DatabaseSchema;
import org.openbullet.settings.UserDataDirectoryProvider;
import org.openbullet.settings.UserDataSettingsOptions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ApplicationServiceTest {
    @TempDir Path work;
    private UserDataDirectoryProvider paths;
    private Path document;
    private Path web;
    private DatabaseSchema schema;
    private static final String CONNECTION = "Data Source=Web/OpenBullet.db;";

    @BeforeEach void setup() throws Exception {
        paths = new UserDataDirectoryProvider(work, new UserDataSettingsOptions("Dane Łódź"));
        document = paths.getPath("OpenBulletSettings.json");
        web = paths.webDatabase(CONNECTION);
        Path reference = work.resolve("reference.db");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + reference.toUri().toASCIIString());
             var sql = db.createStatement()) {
            sql.execute("CREATE TABLE Guests(Id INTEGER PRIMARY KEY, Username TEXT, AccessExpiration TEXT)");
            for (String table : List.of("Hits", "Jobs", "Proxies", "ProxyGroups", "Records", "Wordlists")) {
                sql.execute("CREATE TABLE " + table + "(Id INTEGER PRIMARY KEY)");
            }
        }
        schema = DatabaseBackup.inspectSchema(reference);
        for (Path target : List.of(paths.nativeDatabase(), web)) {
            Files.createDirectories(target.getParent());
            Files.copy(reference, target);
        }
        execute(paths.nativeDatabase(), "INSERT INTO Guests VALUES(1,'desktop-user','2024-01-01 00:00:00')");
        execute(web, "INSERT INTO Guests VALUES(2,'web-user','2025-01-01 00:00:00')");
    }

    private static void execute(Path file, String statement) throws SQLException {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=rw");
             var sql = db.createStatement()) {
            sql.execute(statement);
        }
    }

    @Test void sharedSettingsAndSeparateDatabasesProduceRestrictedViews() throws Exception {
        Files.writeString(document, """
                {"GeneralSettings":{"Culture":"private-locale"},"CustomizationSettings":{"Theme":"Łąka"},
                 "SecuritySettings":{"AdminApiKey":"private-key"}}
                """);
        var before = Files.readAllBytes(document);
        var desktopBytes = Files.readAllBytes(paths.nativeDatabase());
        var webBytes = Files.readAllBytes(web);
        var desktop = ApplicationService.forNative(paths, schema).load();
        var browser = ApplicationService.forWeb(paths, CONNECTION, schema).load();
        assertEquals("desktop-user", desktop.administration().guest(1).orElseThrow().username());
        assertEquals("web-user", browser.administration().guest(2).orElseThrow().username());
        assertEquals(desktop.preferences(), browser.preferences());
        assertEquals("private-locale", browser.preferences().culture());
        assertEquals("Łąka", browser.theme());
        assertTrue(browser.customizationWebJson().contains("Łąka"));
        for (String text : List.of(browser.limitedWebJson(), browser.customizationWebJson(), browser.toString())) {
            assertFalse(text.contains("private-"));
            assertFalse(text.contains("web-user"));
        }
        assertArrayEquals(before, Files.readAllBytes(document));
        assertArrayEquals(desktopBytes, Files.readAllBytes(paths.nativeDatabase()));
        assertArrayEquals(webBytes, Files.readAllBytes(web));
    }

    @Test void refreshesBothSourcesWithoutMutatingPriorSnapshot() throws Exception {
        var app = ApplicationService.forNative(paths, schema);
        var before = app.load();
        assertFalse(Files.exists(document));
        Files.writeString(document, "{\"GeneralSettings\":{\"Culture\":\"pl\"}}");
        execute(paths.nativeDatabase(), "DELETE FROM Guests");
        var after = app.load();
        assertEquals("en", before.preferences().culture());
        assertEquals(1, before.administration().guests().size());
        assertEquals("pl", after.preferences().culture());
        assertTrue(after.administration().guests().isEmpty());
    }

    @Test void missingWebDatabaseDoesNotFallBackToNativeOrCreateFile() throws Exception {
        Files.delete(web);
        var app = ApplicationService.forWeb(paths, CONNECTION, schema);
        assertThrows(SQLException.class, app::load);
        assertFalse(Files.exists(web));
        assertFalse(Files.exists(document));
    }

    @Test void refusesInvalidConnectionWithoutDisclosingIt() {
        var error = assertThrows(IllegalArgumentException.class,
                () -> ApplicationService.forWeb(paths, CONNECTION + "Password=private-key", schema));
        assertFalse(error.getMessage().contains("private-key"));
    }

    @Test void invalidKeysReturnDiagnosticsWithoutGuests() throws Exception {
        execute(web, "INSERT INTO Guests VALUES(2147483648,NULL,'invalid')");
        var result = ApplicationService.forWeb(paths, CONNECTION, schema).load();
        assertEquals(1, result.administration().integrity().invalidIds());
        assertTrue(result.administration().guests().isEmpty());
    }

    @Test void malformedSettingsAndSchemaMismatchAbortTheRead() throws Exception {
        var app = ApplicationService.forWeb(paths, CONNECTION, schema);
        Files.writeString(document, "{");
        assertThrows(IllegalArgumentException.class, app::load);
        Files.delete(document);
        execute(web, "ALTER TABLE Guests ADD COLUMN unexpected TEXT");
        assertThrows(SQLException.class, app::load);
    }
}
