package org.openbullet.migration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openbullet.migration.ApplicationBootstrap.Host;
import org.openbullet.migration.ApplicationDiagnostics.Code;
import org.openbullet.migration.ApplicationDiagnostics.Event;
import org.openbullet.migration.ApplicationDiagnostics.Level;
import org.openbullet.migration.ApplicationDiagnostics.Stage;
import org.openbullet.database.SqliteDatabase;
import org.junit.jupiter.api.io.TempDir;
import org.openbullet.database.DatabaseBackup;
import org.openbullet.database.DatabaseSchema;
import org.openbullet.settings.UserDataDirectoryProvider;
import org.openbullet.settings.UserDataSettingsOptions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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

    @ParameterizedTest
    @EnumSource(Host.class)
    void uiLoadsWithoutDatabaseOrSchemaWhileDiagnosticsStillRequireThem(Host host) throws Exception {
        Files.delete(web);
        Files.delete(paths.nativeDatabase());
        Files.writeString(work.resolve("appsettings.json"), """
                {"Settings":{"UserDataFolder":"unused"},
                 "ConnectionStrings":{"DefaultConnection":"Data Source=Web/OpenBullet.db;"}}
                """);
        Files.writeString(document, "{\"CustomizationSettings\":{\"Theme\":\"Łąka\"}}");
        var env = Map.of("settings__userdatafolder", "Dane Łódź");
        var ui = ApplicationBootstrap.settings(host, work, env).load();
        assertEquals("Łąka", ui.theme());
        assertThrows(SQLException.class, () -> ApplicationBootstrap.start(host, work, schema, env));
        assertFalse(Files.exists(web));
        assertFalse(Files.exists(paths.nativeDatabase()));
    }

    @Test void webUiNeedsNoConnectionAndIgnoresUnrelatedStartupOptions() throws Exception {
        var ui = ApplicationBootstrap.settings(Host.WEB, work, Map.of()).load();
        assertEquals("Default", ui.theme());
        Files.writeString(work.resolve("appsettings.json"), """
                {"Settings:UserDataFolder":"Dane Łódź","ConnectionStrings":{"DefaultConnection":false}}
                """);
        Files.writeString(document, "{\"GeneralSettings\":{\"Culture\":\"pl\"}}");
        var env = Map.of("ConnectionStrings__DefaultConnection", "invalid");
        assertEquals("pl", ApplicationBootstrap.settings(Host.WEB, work, env).load().preferences().culture());
        assertThrows(IllegalArgumentException.class, () -> ApplicationBootstrap.prepare(Host.WEB, work, env));
    }

    @Test void uiKeepsHostConfigurationValidation() throws Exception {
        assertThrows(java.nio.file.NoSuchFileException.class,
                () -> ApplicationBootstrap.settings(Host.NATIVE, work, Map.of()));
        for (String json : List.of("{", "{\"Settings\":{\"UserDataFolder\":false}}")) {
            Files.writeString(work.resolve("appsettings.json"), json);
            assertThrows(IllegalArgumentException.class, () -> ApplicationBootstrap.settings(Host.WEB, work, Map.of()));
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

    @ParameterizedTest
    @EnumSource(Host.class)
    void startsWithRepositoryConfiguration(Host host) throws Exception {
        String project = host == Host.NATIVE ? "OpenBullet2.Native" : "OpenBullet2.Web";
        Files.copy(Path.of("..", "..", project, "appsettings.json"), work.resolve("appsettings.json"));
        var data = Files.createDirectory(work.resolve("UserData"));
        Files.copy(web, data.resolve("OpenBullet.db"));
        var started = ApplicationBootstrap.start(host, work, schema, Map.of());
        assertTrue(started.initial().administration().guest(2).isPresent());
        assertEquals("en", started.initial().preferences().culture());
        assertFalse(Files.exists(data.resolve("OpenBulletSettings.json")));
    }

    @Test void nativeUsesOverriddenFolderAndIgnoresWebDatabase() throws Exception {
        Files.writeString(work.resolve("appsettings.json"), """
                {"Settings":{"UserDataFolder":"unused"},
                 "ConnectionStrings":{"DefaultConnection":"Data Source=Web/OpenBullet.db;"}}
                """);
        var app = ApplicationBootstrap.start(Host.NATIVE, work, schema, Map.of("settings__userdatafolder", "Dane Łódź"));
        assertTrue(app.initial().administration().guest(1).isPresent());
        Files.writeString(document, "{\"GeneralSettings\":{\"Culture\":\"pl\"}}");
        assertEquals("pl", app.service().load().preferences().culture());
        assertEquals("en", app.initial().preferences().culture());
    }

    @Test void webResolvesFolderAndConnectionIndependently() throws Exception {
        Files.writeString(work.resolve("appsettings.json"), """
                {"SETTINGS:UserDataFolder":"Dane Łódź","ConnectionStrings":{"DefaultConnection":"invalid"},
                 "Logging":{"Other":[1,2,3]}}
                """);
        Files.writeString(document, "{\"CustomizationSettings\":{\"Theme\":\"Łąka\"}}");
        var app = ApplicationBootstrap.start(Host.WEB, work, schema, Map.of("ConnectionStrings__DefaultConnection", CONNECTION));
        assertEquals("Łąka", app.initial().theme());
        assertTrue(app.initial().administration().guest(2).isPresent());
    }

    @Test void onlyWebCanStartFromEnvironmentAlone() throws Exception {
        var env = Map.of("ConnectionStrings__DefaultConnection", CONNECTION);
        assertThrows(java.nio.file.NoSuchFileException.class,
                () -> ApplicationBootstrap.start(Host.NATIVE, work, schema, env));
        assertThrows(IllegalArgumentException.class,
                () -> ApplicationBootstrap.start(Host.WEB, work, schema, Map.of()));
        var app = ApplicationBootstrap.start(Host.WEB, work, schema, env);
        assertTrue(app.initial().administration().integrity().valid());
        assertFalse(Files.exists(work.resolve("UserData")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "{", "{} {}", "{\"Settings\":[]}", "{\"Settings\":{\"UserDataFolder\":42}}",
            "{\"Settings\":{},\"settings\":{}}", "{\"Settings:UserDataFolder\":null,\"Settings\":{\"UserDataFolder\":\"a\"}}",
            "{\"ConnectionStrings\":{\"DefaultConnection\":false}}", "{\"Settings:UserDataFolder\":\"private-key\\u0000\"}"})
    void rejectsMalformedStartupSettingsWithoutLeakingValues(String json) throws Exception {
        Files.writeString(work.resolve("appsettings.json"), json);
        var error = assertThrows(IllegalArgumentException.class,
                () -> ApplicationBootstrap.start(Host.NATIVE, work, schema, Map.of()));
        assertFalse(error.getMessage().contains("private-key"));
        assertFalse(Files.exists(work.resolve("UserData")));
    }

    @Test void rejectsAmbiguousEnvironmentOverrides() {
        var env = Map.of("ConnectionStrings__DefaultConnection", CONNECTION,
                "connectionstrings:defaultconnection", "private-key");
        var error = assertThrows(IllegalArgumentException.class,
                () -> ApplicationBootstrap.start(Host.WEB, work, schema, env));
        assertFalse(error.getMessage().contains("private-key"));
    }

    @Test void startupChecksDatabaseBeforeReturningService() throws Exception {
        Files.writeString(work.resolve("appsettings.json"), "{}");
        assertThrows(SQLException.class, () -> ApplicationBootstrap.start(Host.NATIVE, work, schema, Map.of()));
        assertFalse(Files.exists(work.resolve("UserData")));
    }

    private final List<Event> events = new ArrayList<>();

    private ApplicationBootstrap.Started startWithLogs(String json, Map<String, String> overrides) throws Exception {
        Files.writeString(work.resolve("appsettings.json"), json);
        var env = new java.util.HashMap<>(overrides);
        env.put("Settings__UserDataFolder", "Dane Łódź");
        return ApplicationBootstrap.start(Host.NATIVE, work, schema, env, events::add);
    }

    @Test void debugEventsIdentifyStagesWithoutApplicationData() throws Exception {
        Files.writeString(document, """
                {"GeneralSettings":{"Culture":"private-locale"},"SecuritySettings":{"AdminApiKey":"private-key"}}
                """);
        var started = startWithLogs("""
                {"Logging":{"LogLevel":{"Default":"Debug"}},"Serilog":{"MinimumLevel":{"Default":"Error"}}}
                """, Map.of());
        assertEquals(List.of(Code.CONFIGURED, Code.SETTINGS_LOADED, Code.CHECKS_PASSED, Code.READY),
                events.stream().map(Event::code).toList());
        assertEquals(List.of(Stage.CONFIGURATION, Stage.SETTINGS, Stage.DATABASE, Stage.STARTUP),
                events.stream().map(Event::stage).toList());
        assertFalse(events.toString().contains("private"));
        assertFalse(events.toString().contains("desktop-user"));
        assertFalse(events.toString().contains("Łódź"));
        events.clear();
        started.service().load();
        assertEquals(List.of(Code.SETTINGS_LOADED, Code.CHECKS_PASSED), events.stream().map(Event::code).toList());
    }

    @Test void environmentTakesPriorityAndNoneDisablesEventsWithoutHidingFailure() throws Exception {
        var started = startWithLogs("{\"Logging:LogLevel:Default\":\"Debug\"}",
                Map.of("Serilog__MinimumLevel__Default", "None"));
        Files.writeString(document, "{");
        assertThrows(IllegalArgumentException.class, started.service()::load);
        assertTrue(events.isEmpty());
    }

    @Test void warningForInvalidKeysDoesNotAnnounceReadiness() throws Exception {
        execute(paths.nativeDatabase(), "INSERT INTO Guests VALUES(2147483648,NULL,'invalid')");
        var result = startWithLogs("{\"Serilog\":{\"MinimumLevel\":{\"Default\":\"Warning\"}}}", Map.of());
        assertFalse(result.initial().administration().integrity().valid());
        assertEquals(List.of(new Event(Host.NATIVE, Stage.DATABASE, Level.WARNING,
                Code.INTEGRITY_VIOLATIONS, null)), events);
    }

    @Test void reportsInvalidLogLevelWithoutEchoingInput() {
        var error = assertThrows(IllegalArgumentException.class,
                () -> startWithLogs("{}", Map.of("Logging__LogLevel__Default", "private-key")));
        assertFalse(error.getMessage().contains("private-key"));
        assertEquals(List.of(new Event(Host.NATIVE, Stage.CONFIGURATION, Level.ERROR, Code.INVALID_INPUT, null)), events);
    }

    @Test void configurationFailureDoesNotExposeConnectionString() {
        var env = Map.of("ConnectionStrings__DefaultConnection", CONNECTION + "Password=private-key");
        assertThrows(IllegalArgumentException.class,
                () -> ApplicationBootstrap.start(Host.WEB, work, schema, env, events::add));
        assertEquals(List.of(new Event(Host.WEB, Stage.CONFIGURATION, Level.ERROR, Code.INVALID_INPUT, null)), events);
    }

    @Test void reportsMissingNativeFileWithoutPath() {
        assertThrows(java.nio.file.NoSuchFileException.class,
                () -> ApplicationBootstrap.start(Host.NATIVE, work, schema, Map.of(), events::add));
        assertEquals(List.of(new Event(Host.NATIVE, Stage.CONFIGURATION, Level.ERROR, Code.MISSING_FILE, null)), events);
    }

    @Test void logsSettingsFailureOnceAfterSuccessfulStartup() throws Exception {
        var started = startWithLogs("{}", Map.of());
        assertEquals(List.of(new Event(Host.NATIVE, Stage.STARTUP, Level.INFORMATION, Code.READY, null)), events);
        events.clear();
        Files.writeString(document, "{\"GeneralSettings\":{\"Culture\":false}}");
        assertThrows(IllegalArgumentException.class, started.service()::load);
        assertEquals(List.of(new Event(Host.NATIVE, Stage.SETTINGS, Level.ERROR, Code.INVALID_INPUT, null)), events);
    }

    @Test void databaseFailureRetainsDriverClassification() throws Exception {
        Files.delete(paths.nativeDatabase());
        var error = assertThrows(SQLException.class, () -> startWithLogs("{}", Map.of()));
        assertEquals(SqliteDatabase.Failure.CANNOT_OPEN, SqliteDatabase.classify(error));
        assertEquals(List.of(new Event(Host.NATIVE, Stage.DATABASE, Level.ERROR, Code.DATABASE_ERROR,
                SqliteDatabase.Failure.CANNOT_OPEN)), events);
    }

    @Test void brokenLogSinkDoesNotChangeOutcome() throws Exception {
        var env = Map.of("ConnectionStrings__DefaultConnection", CONNECTION);
        var started = ApplicationBootstrap.start(Host.WEB, work, schema, env, event -> {
            throw new IllegalStateException("sink unavailable");
        });
        assertTrue(started.initial().administration().integrity().valid());
        Files.delete(web);
        assertThrows(SQLException.class, started.service()::load);
    }
}
