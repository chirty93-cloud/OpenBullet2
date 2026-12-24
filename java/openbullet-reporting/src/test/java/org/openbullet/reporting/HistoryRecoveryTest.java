package org.openbullet.reporting;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openbullet.reporting.ReportHistory.Step;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class HistoryRecoveryTest {
    @TempDir Path root;
    private Path history;
    private static final int HALTED = 79;

    private static JsonObject report() {
        return JsonParser.parseString("""
                {"command":"report","host":"NATIVE","valid":true,"config":{"status":"passed"},
                 "diagnose":{"status":"passed","tablesChecked":7,"invalidIds":0,"foreignKeyViolations":0},
                 "integrity":{"status":"passed","tablesChecked":7,"invalidIds":0,"foreignKeyViolations":0}}
                """).getAsJsonObject();
    }

    @BeforeEach void setup() throws Exception {
        history = root.resolve("Historia Łódź");
        for (int i = 0; i < 3; i++) ReportHistory.append(history, report(), 3);
    }

    // Only the child JVM runs main. halt bypasses finally blocks and shutdown hooks.
    public static void main(String[] args) throws Exception {
        var stop = Step.valueOf(args[0]);
        int[] remaining = {Integer.parseInt(args[1])};
        ReportHistory.append(Path.of("Historia Łódź"), report(), 1, step -> {
            if (step == stop && --remaining[0] == 0) Runtime.getRuntime().halt(HALTED);
        });
    }

    private void crash(Step step, int occurrence) throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var log = root.resolve("child.log");
        var child = new ProcessBuilder(java.toString(), "-cp", classpath, HistoryRecoveryTest.class.getName(),
                step.name(), Integer.toString(occurrence)).directory(root.toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(child.waitFor(30, TimeUnit.SECONDS));
            assertEquals(HALTED, child.exitValue(), Files.readString(log));
        } finally {
            if (child.isAlive()) child.destroyForcibly().waitFor();
        }
    }

    private Path staging() throws Exception {
        try (var files = Files.list(history)) {
            return files.filter(path -> path.getFileName().toString().startsWith(".rotation-"))
                    .findFirst().orElseThrow();
        }
    }

    private void check(int count, String last) throws Exception {
        var result = ReportHistory.verify(history);
        assertTrue(result.get("valid").getAsBoolean());
        assertEquals(count, result.get("reportsVerified").getAsInt());
        var rows = ReportHistory.list(history).getAsJsonArray("reports");
        assertEquals(last, rows.get(count - 1).getAsJsonObject().get("file").getAsString());
        assertEquals(result, ReportHistory.verify(history));
        try (var files = Files.list(history)) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString().startsWith(".rotation-")));
        }
    }

    @Test void preparedFilesAreDiscarded() throws Exception {
        crash(Step.PREPARED, 1);
        check(3, "report-0000000003.json");
    }

    @Test void firstAppendCanBeRetried() throws Exception {
        try (var files = Files.list(history)) {
            for (var file : files.toList()) Files.delete(file);
        }
        crash(Step.LINKED, 1);
        ReportHistory.append(history, report(), 1);
        check(1, "report-0000000001.json");
    }

    @Test void listRestoresPartiallyMovedPrefix() throws Exception {
        var before = ReportHistory.list(history);
        crash(Step.MOVED, 2);
        assertEquals(before, ReportHistory.list(history));
        check(3, "report-0000000003.json");
    }

    @Test void nextWriterRollsBackBeforeAppending() throws Exception {
        crash(Step.MOVED, 3);
        ReportHistory.append(history, report(), 4);
        check(4, "report-0000000004.json");
    }

    @Test void committedRotationSurvivesProcessExit() throws Exception {
        crash(Step.COMMITTED, 1);
        check(1, "report-0000000004.json");
    }

    @Test void partiallyCleanedRotationResumes() throws Exception {
        crash(Step.CLEANED, 1);
        check(1, "report-0000000004.json");
    }

    @Test void rollbackCanItselfBeInterrupted() throws Exception {
        crash(Step.MOVED, 3);
        crash(Step.RESTORED, 1);
        crash(Step.UNLINKED, 1);
        check(3, "report-0000000003.json");
    }

    @Test void damagedBackupBlocksRecoveryBeforeAnyMove() throws Exception {
        crash(Step.MOVED, 2);
        var stage = staging();
        var first = stage.resolve("report-0000000001.json");
        Files.writeString(first, Files.readString(first) + " ");
        assertThrows(IllegalArgumentException.class, () -> ReportHistory.verify(history));
        assertThrows(IllegalArgumentException.class, () -> ReportHistory.append(history, report(), 1));
        assertTrue(Files.exists(first));
        assertTrue(Files.exists(stage.resolve("report-0000000002.json")));
    }

    @Test void failedCommitVerificationKeepsExpiredReports() throws Exception {
        crash(Step.COMMITTED, 1);
        var stage = staging();
        var manifest = history.resolve(".history.sha256");
        var saved = Files.readAllBytes(manifest);
        Files.writeString(manifest, "broken");
        assertThrows(IllegalArgumentException.class, () -> ReportHistory.verify(history));
        assertTrue(Files.exists(stage.resolve("report-0000000001.json")));
        Files.write(manifest, saved);
        check(1, "report-0000000004.json");
    }

    @Test void liveWriterPreventsRecovery() throws Exception {
        crash(Step.MOVED, 1);
        var stage = staging();
        try (var channel = java.nio.channels.FileChannel.open(history.resolve(".history.lock"),
                java.nio.file.StandardOpenOption.WRITE); var lock = channel.lock()) {
            assertThrows(java.nio.channels.OverlappingFileLockException.class, () -> ReportHistory.list(history));
            assertTrue(lock.isValid());
            assertTrue(Files.exists(stage.resolve("report-0000000001.json")));
        }
        check(3, "report-0000000003.json");
    }

    @Test void unknownStagedFilesArePreserved() throws Exception {
        crash(Step.COMMITTED, 1);
        var extra = Files.writeString(staging().resolve("notes"), "keep");
        assertThrows(IllegalArgumentException.class, () -> ReportHistory.verify(history));
        assertEquals("keep", Files.readString(extra));
        Files.delete(extra);
        check(1, "report-0000000004.json");
    }

    @Test void multipleStagingDirectoriesAreAmbiguous() throws Exception {
        crash(Step.MOVED, 1);
        var extra = Files.createDirectory(history.resolve(".rotation-42"));
        assertThrows(IllegalArgumentException.class, () -> ReportHistory.list(history));
        Files.delete(extra);
        check(3, "report-0000000003.json");
    }

    @Test void browseIsReadOnlyAndRejectsPendingOrDamagedHistory() throws Exception {
        var entries = ReportHistory.browse(history);
        assertEquals(3, entries.size());
        assertEquals("baseline", entries.getFirst().trend());
        assertEquals("unchanged", entries.getLast().since(entries.getFirst()).trend());
        assertThrows(IllegalArgumentException.class, () -> entries.getFirst().since(entries.getLast()));
        var pending = Files.createDirectory(history.resolve(".rotation-4"));
        assertThrows(IllegalArgumentException.class, () -> ReportHistory.browse(history));
        assertTrue(Files.isDirectory(pending));
        Files.delete(pending);
        Files.writeString(history.resolve("report-0000000002.json"), " ");
        assertThrows(Exception.class, () -> ReportHistory.browse(history));
    }

    @Test void browseDistinguishesMissingCountsAndValidatesManifest() throws Exception {
        var failed = JsonParser.parseString("""
                {"command":"report","host":"NATIVE","valid":false,"config":{"status":"failed","error":"private"},
                 "diagnose":{"status":"skipped"},"integrity":{"status":"skipped"}}
                """).getAsJsonObject();
        ReportHistory.append(history, failed, 2);
        var entries = ReportHistory.browse(history);
        assertEquals("unknown", entries.getLast().since(entries.getFirst()).trend());
        assertNull(entries.getLast().counts());
        assertFalse(entries.toString().contains("private"));
        Files.delete(history.resolve(".history.sha256"));
        assertThrows(IllegalArgumentException.class, () -> ReportHistory.browse(history));
    }
}
