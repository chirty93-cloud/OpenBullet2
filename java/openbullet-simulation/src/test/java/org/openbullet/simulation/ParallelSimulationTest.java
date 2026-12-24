package org.openbullet.simulation;

import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.List;

import static java.time.Duration.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.simulation.ControlScenario.*;
import static org.openbullet.simulation.ControlScenario.Health.*;
import static org.openbullet.simulation.ParallelSimulation.*;

class ParallelSimulationTest {
    private static ControlScenario track(int end, Reading... rows) {
        return new ControlScenario(Control.AUDIT_LOGGING, ofSeconds(end), ZERO, List.of(rows));
    }

    @Test void simultaneousChangesAndOverlappingOutagesCountOnce() {
        var a = track(10, new Reading(ZERO, AVAILABLE), new Reading(ofSeconds(4), UNAVAILABLE));
        var b = new ControlScenario(Control.SERVICE_AVAILABILITY, ofSeconds(10), ZERO,
                List.of(new Reading(ofSeconds(2), AVAILABLE), new Reading(ofSeconds(4), UNAVAILABLE),
                        new Reading(ofSeconds(7), AVAILABLE)));
        var s = evaluate(List.of(a, b, track(12, new Reading(ZERO, AVAILABLE))));
        assertEquals(ofSeconds(2), s.allAvailable());
        assertEquals(ofSeconds(6), s.anyUnavailable());
        assertEquals(ofSeconds(2), s.unresolved());
        assertEquals(new Comparison(ofSeconds(8), ofSeconds(3), ZERO), s.tracks().get(1).comparison());
        assertEquals("37.50", s.tracks().get(1).comparison().deltaPoints().orElseThrow().toString());
    }

    @Test void clipsAtShortestEndAndIgnoresReadingExactlyAtEnd() {
        var a = track(20, new Reading(ZERO, AVAILABLE), new Reading(ofSeconds(5), UNAVAILABLE));
        var b = track(5, new Reading(ZERO, UNAVAILABLE), new Reading(ofSeconds(1), AVAILABLE));
        var s = evaluate(List.of(a, b));
        assertEquals(ofSeconds(5), s.horizon());
        assertEquals(ZERO, s.tracks().getFirst().result().unavailable());
        assertEquals("-20.00", s.tracks().getLast().comparison().deltaPoints().orElseThrow().toString());
        assertEquals(2, a.readings().size());
    }

    @Test void missingDataDoesNotSuppressAnOutageOrProduceADelta() {
        var s = evaluate(List.of(track(6), track(6, new Reading(ofSeconds(1), UNAVAILABLE))));
        assertEquals(ofSeconds(5), s.anyUnavailable());
        assertEquals(ofSeconds(1), s.unresolved());
        assertTrue(s.tracks().getLast().comparison().deltaPoints().isEmpty());
    }

    @Test void preservesNanosecondsAndHandlesLongWindows() {
        var end = ofSeconds(Long.MAX_VALUE, 999999999);
        var a = new ControlScenario(Control.RATE_LIMITING, end, ZERO, List.of(new Reading(ofNanos(1), AVAILABLE)));
        var s = evaluate(List.of(a, a));
        assertEquals(ofNanos(1), s.unresolved());
        assertEquals(end.minusNanos(1), s.allAvailable());
        assertEquals("100.00", percent(end, end).orElseThrow().toString());
    }

    @Test void requiresMultipleInputs() {
        assertThrows(IllegalArgumentException.class, () -> evaluate(List.of(track(2))));
    }
}
