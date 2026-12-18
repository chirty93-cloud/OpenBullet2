package org.openbullet.migration;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AdminCliTest {
    @TempDir Path root;
    private Path file, reference;
    private String out, err;

    @BeforeEach void setup() throws Exception {
        reference = root.resolve("trusted.db");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + reference.toUri().toASCIIString());
             var sql = db.createStatement()) {
            sql.execute("CREATE TABLE Guests(Id INTEGER PRIMARY KEY, Username TEXT, AccessExpiration TEXT)");
            for (String name : List.of("Hits", "Jobs", "Proxies", "ProxyGroups", "Records", "Wordlists")) {
                sql.execute("CREATE TABLE " + name + "(Id INTEGER PRIMARY KEY)");
            }
            sql.execute("CREATE TABLE links(guest INTEGER REFERENCES Guests(Id))");
        }
        var dir = Files.createDirectory(root.resolve("Dane Łódź"));
        file = Files.copy(reference, dir.resolve("OpenBullet.db"));
        Files.writeString(root.resolve("appsettings.json"), """
                {"Settings":{"UserDataFolder":"Dane Łódź"},
                 "ConnectionStrings":{"DefaultConnection":"Data Source=Dane Łódź/OpenBullet.db;"}}
                """);
        Files.writeString(dir.resolve("OpenBulletSettings.json"), """
                {"GeneralSettings":{"Culture":"private-locale"},"SecuritySettings":{"AdminApiKey":"private-key"}}
                """);
        execute("INSERT INTO Guests VALUES(1,'private-name','2024-01-01 00:00:00')");
    }

    private void execute(String statement) throws Exception {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString());
             var sql = db.createStatement()) {
            sql.execute("PRAGMA foreign_keys=OFF");
            sql.execute(statement);
        }
    }

    private void run(int expected, String... args) {
        var stdout = new ByteArrayOutputStream();
        var stderr = new ByteArrayOutputStream();
        int status = AdminCli.run(args, Map.of(), new PrintStream(stdout), new PrintStream(stderr));
        out = stdout.toString();
        err = stderr.toString();
        assertEquals(expected, status, err);
        assertFalse((out + err).contains("private-"));
        assertFalse((out + err).contains(root.toString()));
    }

    private JsonObject report() {
        return JsonParser.parseString(out).getAsJsonObject();
    }

    @Test void helpAndUsageDoNotEchoInput() {
        run(0, "--help");
        assertTrue(out.contains("integrity"));
        run(2);
        run(2, "diagnose", "native", "private-arg");
        run(2, "config", "private-host", ".");
        assertTrue(out.isEmpty());
    }

    @Test void configDoesNotRequireOrCreateDatabase() throws Exception {
        Files.delete(file);
        run(0, "config", "native", root.toString());
        assertTrue(report().get("valid").getAsBoolean());
        assertFalse(Files.exists(file));
    }

    @Test void malformedConfigurationIsRedacted() throws Exception {
        Files.writeString(root.resolve("appsettings.json"), "{\"ConnectionStrings:DefaultConnection\":\"private-key\"}");
        run(1, "config", "web", root.toString());
        assertTrue(out.isEmpty());
        assertTrue(err.contains("INVALID_INPUT"));
    }

    @Test void diagnosticsSeparateEventsFromJson() {
        run(0, "diagnose", "web", root.toString(), reference.toString());
        assertTrue(err.contains("READY"));
        assertEquals(7, report().get("tablesChecked").getAsInt());
        assertTrue(report().get("valid").getAsBoolean());
    }

    @Test void integrityIsReadOnlyAndIndependentOfSettings() throws Exception {
        Files.delete(root.resolve("appsettings.json"));
        var before = Files.readAllBytes(file);
        run(0, "integrity", file.toString(), reference.toString());
        assertEquals("ok", report().get("integrityCheck").getAsString());
        assertTrue(report().get("valid").getAsBoolean());
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test void violationsProduceNonzeroExitAndCounts() throws Exception {
        execute("INSERT INTO Guests VALUES(2147483648,NULL,'invalid')");
        execute("INSERT INTO links VALUES(999)");
        run(1, "integrity", file.toString(), reference.toString());
        assertEquals(1, report().get("foreignKeyViolations").getAsInt());
        assertEquals(1, report().get("invalidIds").getAsInt());
        assertFalse(report().get("valid").getAsBoolean());
        run(1, "diagnose", "native", root.toString(), reference.toString());
        assertTrue(err.contains("INTEGRITY_VIOLATIONS"));
        assertFalse(report().get("valid").getAsBoolean());
    }

    @Test void rejectsSelfReferenceAndMissingInput() throws Exception {
        run(1, "integrity", file.toString(), file.toString());
        run(1, "diagnose", "native", root.toString(), file.toString());
        Files.delete(file);
        run(1, "integrity", file.toString(), reference.toString());
        assertFalse(Files.exists(file));
    }

    @Test void corruptionAndSchemaMismatchDoNotPublishPartialReports() throws Exception {
        execute("ALTER TABLE Guests ADD COLUMN extra TEXT");
        run(1, "integrity", file.toString(), reference.toString());
        assertTrue(out.isEmpty());
        Files.writeString(file, "private-not-a-database");
        run(1, "integrity", file.toString(), reference.toString());
        assertTrue(out.isEmpty());
        assertTrue(err.contains("DATABASE_"));
    }

    private String status(String name) {
        return report().getAsJsonObject(name).get("status").getAsString();
    }

    @Test void summarySupportsBothHostsAndNativePathSeparators() throws Exception {
        var before = Files.readAllBytes(file);
        for (String host : List.of("native", "web")) {
            run(0, "report", host, root.resolve(".").toString(), reference.toString());
            assertTrue(report().get("valid").getAsBoolean());
            for (String stage : List.of("config", "diagnose", "integrity")) assertEquals("passed", status(stage));
            assertEquals(7, report().getAsJsonObject("integrity").get("tablesChecked").getAsInt());
            assertTrue(err.contains("READY"));
        }
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test void summarySkipsDependentChecksOnConfigurationFailure() throws Exception {
        Files.delete(root.resolve("appsettings.json"));
        run(1, "report", "native", root.toString(), reference.toString());
        assertEquals("failed", status("config"));
        assertEquals("skipped", status("diagnose"));
        assertEquals("skipped", status("integrity"));
        assertFalse(report().get("valid").getAsBoolean());
    }

    @Test void summaryStillChecksDatabaseAfterSettingsFailure() throws Exception {
        Files.writeString(file.resolveSibling("OpenBulletSettings.json"), "{private-invalid");
        run(1, "report", "web", root.toString(), reference.toString());
        assertEquals("failed", status("diagnose"));
        assertEquals("passed", status("integrity"));
        assertFalse(report().get("valid").getAsBoolean());
    }

    @Test void summaryReportsViolationsSeparately() throws Exception {
        execute("INSERT INTO links VALUES(999)");
        run(1, "report", "native", root.toString(), reference.toString());
        for (String stage : List.of("diagnose", "integrity")) {
            assertEquals("failed", status(stage));
            assertEquals(1, report().getAsJsonObject(stage).get("foreignKeyViolations").getAsInt());
        }
    }

    @Test void summaryRejectsSameFileEvenWithRelativeSegments() {
        run(1, "report", "native", root.toString(), file.resolveSibling(".").resolve(file.getFileName()).toString());
        assertEquals("passed", status("config"));
        for (String stage : List.of("diagnose", "integrity")) {
            assertEquals("FILE_ERROR", report().getAsJsonObject(stage).get("error").getAsString());
        }
        run(2, "report", "native", root.toString());
        assertTrue(out.isEmpty());
    }
}
