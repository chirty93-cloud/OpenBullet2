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

    @Test void metadataCommandsWorkWithoutConfigurationOrDatabase() throws Exception {
        Files.delete(file);
        Files.delete(root.resolve("appsettings.json"));
        run(0, "--version");
        assertEquals("OpenBullet Migration " + org.openbullet.info.ApplicationInfo.buildVersion(), out.strip());
        run(0, "--license");
        assertEquals(org.openbullet.info.ApplicationInfo.license(), out);
        run(2, "--license", "private-arg");
        assertTrue(out.isEmpty());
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
        run(1, "diagnose", "web", root.toString(), reference.toString());
        assertTrue(err.contains("FILE_ERROR"));
        assertTrue(out.isEmpty());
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

    private Path history() {
        return root.resolve("Historia Łódź");
    }

    private void save(int expected) {
        run(expected, "report", "native", root.toString(), reference.toString(), "--history", history().toString());
    }

    private String entry(int number) {
        return history().resolve("report-000000000" + number + ".json").toString();
    }

    @Test void tracksRegressionAndRecoveryAcrossMissingMeasurement() throws Exception {
        save(0);
        assertFalse(report().has("recordedAt"));
        save(0);
        run(1, "report", "native", root.toString(), file.toString(), "--history", history().toString());
        execute("INSERT INTO links VALUES(999)");
        save(1);
        execute("DELETE FROM links");
        save(0);
        run(0, "history", history().toString());
        var rows = report().getAsJsonArray("reports");
        assertEquals(5, rows.size());
        var trends = List.of("baseline", "unchanged", "unknown", "regression", "improvement");
        for (int i = 0; i < trends.size(); i++) {
            var row = rows.get(i).getAsJsonObject();
            assertEquals(trends.get(i), row.get("trend").getAsString());
            assertTrue(row.has("recordedAt"));
        }
        assertEquals("report-0000000002.json", rows.get(3).getAsJsonObject().get("baselineFile").getAsString());
        run(1, "compare", entry(3), entry(4));
        assertEquals("unknown", report().get("trend").getAsString());
        assertFalse(report().has("invalidIdsDelta"));
        run(0, "compare", entry(4), entry(5));
        assertEquals(-1, report().get("foreignKeyViolationsDelta").getAsInt());
    }

    @Test void increasingIdsOutweighDecreasingForeignKeyViolations() throws Exception {
        execute("INSERT INTO links VALUES(999)");
        save(1);
        execute("DELETE FROM links");
        execute("INSERT INTO Hits VALUES(2147483648)");
        save(1);
        run(1, "compare", entry(1), entry(2));
        assertEquals("regression", report().get("trend").getAsString());
        assertEquals(1, report().get("invalidIdsDelta").getAsInt());
        assertEquals(-1, report().get("foreignKeyViolationsDelta").getAsInt());
        run(1, "history", history().toString());
        assertFalse(report().get("valid").getAsBoolean());
    }

    @Test void rejectsMixedHostsWithoutReplacingHistory() throws Exception {
        save(0);
        var original = Files.readString(Path.of(entry(1)));
        run(1, "report", "web", root.toString(), reference.toString(), "--history", history().toString());
        assertTrue(out.isEmpty());
        assertFalse(Files.exists(Path.of(entry(2))));
        assertEquals(original, Files.readString(Path.of(entry(1))));
        run(0, "report", "web", root.toString(), reference.toString());
        var web = Files.writeString(root.resolve("web.json"), out);
        run(1, "compare", entry(1), web.toString());
        assertTrue(out.isEmpty());
    }

    @Test void comparisonAcceptsStandaloneReportsAndSuppressesExtraFields() throws Exception {
        run(0, "report", "native", root.toString(), reference.toString());
        var standalone = report();
        standalone.addProperty("extra", "private-value");
        var before = Files.writeString(root.resolve("before.json"), standalone.toString());
        save(0);
        run(0, "compare", before.toString(), entry(1));
        assertEquals("unchanged", report().get("trend").getAsString());
        assertFalse(report().has("extra"));
    }

    @Test void malformedHistoryFailsWithoutPartialOutput() throws Exception {
        save(0);
        String original = Files.readString(Path.of(entry(1)));
        for (String invalid : List.of("{private-invalid", original.replace("\"valid\":true", "\"valid\":false"),
                original.replace("\"invalidIds\":0", "\"invalidIds\":-1"),
                original.replace("\"invalidIds\":0", "\"invalidIds\":1,\"invalidIds\":0"),
                "x".repeat(17000))) {
            Files.writeString(Path.of(entry(2)), invalid);
            run(1, "history", history().toString());
            assertTrue(out.isEmpty());
            assertTrue(err.contains("REPORT_ERROR"));
        }
    }

    @Test void unavailableOrDifferentCoverageIsNeverAZeroDelta() throws Exception {
        Files.createDirectory(history());
        run(1, "history", history().toString());
        assertTrue(report().getAsJsonArray("reports").isEmpty());
        save(0);
        var changed = report();
        var full = changed.getAsJsonObject("integrity");
        full.addProperty("tablesChecked", 6);
        full.addProperty("status", "failed");
        changed.addProperty("valid", false);
        Files.writeString(Path.of(entry(2)), changed.toString());
        run(1, "compare", entry(1), entry(2));
        assertEquals("unknown", report().get("trend").getAsString());
        assertFalse(report().has("invalidIdsDelta"));
    }

    @Test void historyIsOptInAndCannotOverwriteDatabase() throws Exception {
        var before = Files.readAllBytes(file);
        run(0, "report", "native", root.toString(), reference.toString());
        assertFalse(Files.exists(history()));
        run(1, "report", "native", root.toString(), reference.toString(), "--history", file.toString());
        assertArrayEquals(before, Files.readAllBytes(file));
        run(2, "report", "native", root.toString(), reference.toString(), "--history");
        run(2, "history");
        run(2, "compare", entry(1));
    }

    private void rotate(int expected, String keep) {
        run(expected, "report", "native", root.toString(), reference.toString(),
                "--history", history().toString(), "--keep", keep);
    }

    private void verifyHistory(int expected, int count) {
        run(expected, "verify-history", history().toString());
        assertEquals(expected == 0, report().get("valid").getAsBoolean());
        assertEquals(count, report().get("reportsVerified").getAsInt());
    }

    @Test void rotationPreservesSequenceAndUnrelatedFiles() throws Exception {
        save(0);
        var other = Files.writeString(history().resolve("report-notes.json"), "private-value");
        save(0);
        rotate(0, "2");
        verifyHistory(0, 2);
        assertFalse(Files.exists(Path.of(entry(1))));
        run(0, "history", history().toString());
        assertTrue(report().get("verified").getAsBoolean());
        assertEquals("baseline", report().getAsJsonArray("reports").get(0).getAsJsonObject()
                .get("trend").getAsString());
        rotate(0, "1");
        verifyHistory(0, 1);
        assertTrue(Files.exists(Path.of(entry(4))));
        assertFalse(Files.exists(Path.of(entry(3))));
        assertEquals("private-value", Files.readString(other));
        save(0);
        verifyHistory(0, 2);
    }

    @Test void archiveIntegrityIsIndependentOfDatabaseHealth() throws Exception {
        execute("INSERT INTO links VALUES(999)");
        rotate(1, "1");
        verifyHistory(0, 1);
        run(1, "history", history().toString());
        assertTrue(report().get("verified").getAsBoolean());
    }

    @Test void validJsonEditBlocksHistoryAndRotation() throws Exception {
        save(0);
        save(0);
        var first = Path.of(entry(1));
        Files.writeString(first, Files.readString(first) + " ");
        verifyHistory(1, 0);
        run(1, "history", history().toString());
        assertTrue(out.isEmpty());
        rotate(1, "1");
        assertTrue(Files.exists(first));
        assertTrue(Files.exists(Path.of(entry(2))));
        assertFalse(Files.exists(Path.of(entry(3))));
    }

    @Test void detectsMissingNewestReportAndMissingOrInvalidManifest() throws Exception {
        save(0);
        save(0);
        var manifest = history().resolve(".history.sha256");
        var original = Files.readAllBytes(manifest);
        Files.writeString(manifest, "private-invalid");
        verifyHistory(1, 0);
        Files.delete(manifest);
        verifyHistory(1, 0);
        rotate(1, "1");
        Files.write(manifest, original);
        verifyHistory(0, 2);
        Files.delete(Path.of(entry(2)));
        verifyHistory(1, 0);
    }

    @Test void legacyHistoryRequiresBaselineBeforeRotation() throws Exception {
        run(0, "report", "native", root.toString(), reference.toString());
        var legacy = report();
        legacy.addProperty("recordedAt", "2026-01-01T00:00:00Z");
        Files.createDirectory(history());
        Files.writeString(Path.of(entry(1)), legacy.toString());
        run(0, "history", history().toString());
        assertFalse(report().get("verified").getAsBoolean());
        verifyHistory(1, 0);
        rotate(1, "1");
        save(0);
        verifyHistory(0, 2);
        rotate(0, "1");
        verifyHistory(0, 1);
    }

    @Test void invalidRetentionNeverCreatesArchive() {
        for (String value : List.of("0", "-1", "1.5", "999999999999", "private-arg")) rotate(2, value);
        run(2, "verify-history");
        assertFalse(Files.exists(history()));
    }

    @Test void concurrentWriterCannotPrune() throws Exception {
        save(0);
        try (var channel = java.nio.channels.FileChannel.open(history().resolve(".history.lock"),
                java.nio.file.StandardOpenOption.WRITE); var lock = channel.lock()) {
            rotate(1, "1");
            assertTrue(lock.isValid());
        }
        verifyHistory(0, 1);
        assertTrue(Files.exists(Path.of(entry(1))));
    }

    @Test void changelogListsSearchesAndSelectsAnExactVersion() {
        var notes = org.openbullet.info.ReleaseNotes.bundled();
        run(0, "changelog");
        assertEquals(notes.markdown(), out);
        run(0, "changelog", "--list");
        assertEquals(notes.releases().stream().map(r -> r.title()).toList(), out.lines().toList());
        run(0, "changelog", "0.1.1");
        assertEquals(notes.releases().stream().filter(r -> r.version().equals("0.1.1"))
                .findFirst().orElseThrow().markdown(), out.stripTrailing());
        run(0, "changelog", "--search", "2024-07-01");
        assertEquals(List.of("0.3.0 (2024-07-01)", "0.2.5 (2024-07-01)"), out.lines().toList());
    }

    @Test void changelogReportsMissingMatchesAndInvalidArguments() {
        run(1, "changelog", "--search", "private-query");
        assertTrue(out.isEmpty());
        run(1, "changelog", "999.1.1");
        run(2, "changelog", "--search");
        run(2, "changelog", "--search", " ");
        run(2, "changelog", "--list", "private-path");
    }

    @Test void changelogRangeSupportsMarkdownTitlesAndScopedSearch() {
        run(0, "changelog", "--between", "0.2.5", "0.3.1");
        assertEquals(List.of("## 0.3.1 (2024-07-10)", "## 0.3.0 (2024-07-01)"),
                out.lines().filter(line -> line.startsWith("## ")).toList());
        run(0, "changelog", "--between", "0.2.5", "0.3.1", "--list");
        assertEquals(List.of("0.3.1 (2024-07-10)", "0.3.0 (2024-07-01)"), out.lines().toList());
        run(0, "changelog", "--between", "0.2.5", "0.3.1", "--search", "2024-07-01");
        assertEquals("0.3.0 (2024-07-01)", out.strip());
        run(1, "changelog", "--between", "0.2.5", "0.3.1", "--search", "private-query");
    }

    @Test void changelogRangeValidatesBothVersionsAndOptions() {
        run(0, "changelog", "--between", "0.3.0", "0.3.0");
        assertTrue(out.isEmpty());
        run(1, "changelog", "--between", "0.3.0", "999.0.0");
        run(2, "changelog", "--between", "0.3.0", "0.2.5");
        run(2, "changelog", "--between", "0.3.0");
        run(2, "changelog", "--between", "private-version", "0.3.0");
        run(2, "changelog", "--between", "0.2.5", "0.3.0", "--search");
    }

    @Test void exportRespectsComparisonSearchAndRefusesOverwrite() throws Exception {
        var target = root.resolve("private-export.md");
        run(0, "changelog", "--between", "0.2.5", "0.3.1", "--search", "2024-07-01", "--export", target.toString());
        assertTrue(out.isEmpty());
        String content = Files.readString(target);
        assertEquals(List.of("## 0.3.0 (2024-07-01)"), content.lines().filter(line -> line.startsWith("## ")).toList());
        run(1, "changelog", "--between", "0.2.5", "0.3.1", "--export", target.toString());
        assertEquals(content, Files.readString(target));
        var unicode = root.resolve("Porównanie wydań.md");
        run(0, "changelog", "--between", "0.2.5", "0.3.0", "--export", unicode.toUri().toASCIIString());
        assertEquals(content, Files.readString(unicode));
    }

    @Test void invalidOrEmptyExportCreatesNoFile() {
        var target = root.resolve("private-export.pdf");
        run(2, "changelog", "--between", "0.2.5", "0.3.1", "--export", target + ".txt");
        run(1, "changelog", "--between", "0.2.5", "0.2.5", "--export", target.toString());
        run(1, "changelog", "--between", "0.2.5", "0.3.1", "--search", "private-query", "--export", target.toString());
        assertFalse(Files.exists(target));
    }

    @Test void diagnosticExportsLeaveJsonAndHistoryIntact() throws Exception {
        var output = root.resolve("private-export.html");
        var history = root.resolve("history");
        run(0, "report", "web", root.toString(), reference.toString(), "--history", history.toString(),
                "--keep", "2", "--export", output.toString());
        assertTrue(report().get("valid").getAsBoolean());
        var html = Files.readString(output);
        assertTrue(html.contains("Configuration") && html.contains("Tables checked: 7"));
        assertFalse(html.contains("private") || html.contains(root.toString()));
        run(0, "verify-history", history.toString());
        run(0, "diagnose", "web", root.toString(), reference.toString(), "--export", root.resolve("checks.pdf").toString());
        assertEquals(7, report().get("tablesChecked").getAsInt());
        assertTrue(Files.size(root.resolve("checks.pdf")) > 1000);
    }

    @Test void integrityExportsViolationsAndKeepsFailureExit() throws Exception {
        execute("INSERT INTO links VALUES(999)");
        var target = root.resolve("private-export.md");
        run(1, "integrity", file.toString(), reference.toString(), "--export", target.toString());
        assertFalse(report().get("valid").getAsBoolean());
        var markdown = Files.readString(target);
        assertTrue(markdown.contains("failed") && markdown.contains("Foreign key violations: 1"));
        assertFalse(markdown.contains("private"));
        run(1, "integrity", file.toString(), reference.toString(), "--export", target.toString());
        assertTrue(err.contains("Cannot save"));
        run(2, "integrity", file.toString(), reference.toString(), "--export", "private-file.csv");
    }

    @Test void partialReportDistinguishesFailedAndSkippedWithoutPaths() throws Exception {
        var target = root.resolve("partial.md");
        run(1, "report", "native", root.resolve("private-missing").toString(), reference.toString(),
                "--export", target.toString());
        var markdown = Files.readString(target);
        assertTrue(markdown.contains("failed (FILE_ERROR)") && markdown.contains("skipped"));
        assertFalse(markdown.contains("private") || markdown.contains("Tables checked"));
    }

    @Test void missingDatabaseExportsOnlyPublicFailureCode() throws Exception {
        var target = root.resolve("failure.md");
        run(1, "integrity", root.resolve("private-missing").toString(), reference.toString(),
                "--export", target.toString());
        assertTrue(out.isEmpty());
        assertEquals("## Database integrity\nfailed (FILE_ERROR)\n", Files.readString(target));
    }
}
