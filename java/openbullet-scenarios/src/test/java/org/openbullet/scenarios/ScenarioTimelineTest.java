package org.openbullet.scenarios;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openbullet.simulation.ControlScenario;
import org.openbullet.simulation.ControlScenario.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.scenarios.ScenarioTimeline.*;

class ScenarioTimelineTest {
    private final Duration end = Duration.ofSeconds(10);
    private final ControlScenario empty = new ControlScenario(Control.AUDIT_LOGGING, end, Duration.ZERO, List.of());
    private final Reading first = new Reading(Duration.ofNanos(1), Health.AVAILABLE);

    @Test void representsMissingCoverageWithoutInventingReadings() {
        assertEquals(List.of(new Segment(Duration.ZERO, end, Health.UNKNOWN, -1)), segments(empty));
        assertEquals(List.of(new Segment(Duration.ZERO, first.offset(), Health.UNKNOWN, -1),
                new Segment(first.offset(), end, Health.AVAILABLE, 0)), segments(edit(empty, -1, first)));
    }

    @Test void movesAndRemovesExactReadingsWithoutChangingTheSource() {
        var later = new Reading(Duration.ofSeconds(5), Health.UNAVAILABLE);
        var source = edit(edit(empty, -1, later), -1, first);
        var moved = new Reading(Duration.ofSeconds(6), Health.UNKNOWN);
        var result = edit(source, 0, moved);
        assertEquals(List.of(later, moved), result.readings());
        assertEquals(List.of(first, later), source.readings());
        assertEquals(empty, remove(remove(result, 0), 0));
    }

    @Test void rejectsCollisionsAndEndpoints() {
        var source = edit(empty, -1, first);
        assertThrows(IllegalArgumentException.class, () -> edit(source, -1, first));
        assertThrows(IllegalArgumentException.class, () -> edit(source, 0, new Reading(end, Health.UNKNOWN)));
        assertThrows(IndexOutOfBoundsException.class, () -> remove(source, -1));
        assertEquals(List.of(first), source.readings());
    }

    @Test void libraryUsesLocalNamesAndNeverReplacesFiles(@TempDir Path root) throws IOException {
        var folder = root.resolve("Scenarios");
        var library = new ScenarioLibrary(folder);
        assertTrue(library.names().isEmpty());
        for (String invalid : List.of("../out", "a/b", "nul", "COM1", "x ", "a".repeat(65)))
            assertThrows(IllegalArgumentException.class, () -> library.add(invalid, empty));
        library.add("Łódź 1", empty);
        library.add("A", empty);
        Files.writeString(folder.resolve("ignored.tmp"), "");
        assertEquals(List.of("A", "Łódź 1"), library.names());
        assertThrows(IOException.class, () -> library.add("A", edit(empty, -1, first)));
        assertEquals(empty, new ScenarioLibrary(folder).load("A").scenario());
        Files.writeString(folder.resolve("A.json"), "{");
        assertThrows(IOException.class, () -> library.load("A"));
    }
}
