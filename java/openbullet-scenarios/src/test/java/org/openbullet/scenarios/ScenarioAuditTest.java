package org.openbullet.scenarios;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.scenarios.ScenarioAudit.Status.*;

class ScenarioAuditTest {
    @TempDir Path root;
    private static final String VALID = """
            {"schemaVersion":1,"control":"AUDIT_LOGGING","horizonSeconds":10,
            "allowedInterruptionSeconds":1,"readings":[{"offsetSeconds":0,"health":"AVAILABLE"}]}
            """;

    @Test void separatesInvalidInputsFromSimulationFailures() throws Exception {
        var library = new ScenarioLibrary(root);
        Files.writeString(root.resolve("A.json"), "{");
        Files.writeString(root.resolve("B.json"), VALID.replace("Version\":1", "Version\":3"));
        Files.writeString(root.resolve("C.json"), VALID.replace("AVAILABLE", "UNAVAILABLE"));
        Files.writeString(root.resolve("D.json"), VALID.replace("AVAILABLE", "UNKNOWN"));
        library.add("E", ScenarioJson.decode(VALID).scenario());
        Files.writeString(root.resolve("other.txt"), VALID);
        var audit = ScenarioAudit.inspect(library, () -> false, _ -> {});
        assertEquals(5, audit.entries().size());
        for (var status : ScenarioAudit.Status.values()) assertEquals(1, audit.count(status));
        assertEquals(3, audit.readings());
        assertEquals(2, audit.entries().getLast().version());
        assertEquals("{", Files.readString(root.resolve("A.json")));
    }

    @Test void handlesOneThousandLibraryEntries() throws Exception {
        for (int i = 0; i < 1000; i++) Files.writeString(root.resolve(i + ".json"), VALID);
        var progress = new AtomicInteger();
        var audit = ScenarioAudit.inspect(new ScenarioLibrary(root), () -> false, progress::set);
        assertEquals(1000, progress.get());
        assertEquals(1000, audit.count(PASSED));
        assertEquals(1000, audit.readings());
    }

    @Test void cancellationDoesNotReturnAnIncompleteAudit() throws Exception {
        var library = new ScenarioLibrary(root);
        assertTrue(ScenarioAudit.inspect(library, () -> false, _ -> {}).entries().isEmpty());
        Files.writeString(root.resolve("A.json"), VALID);
        Files.writeString(root.resolve("B.json"), VALID);
        var progress = new AtomicInteger();
        assertThrows(CancellationException.class,
                () -> ScenarioAudit.inspect(library, () -> progress.get() == 1, progress::set));
        assertEquals(1, progress.get());
    }
}
