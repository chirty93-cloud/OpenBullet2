package org.openbullet.simulation;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.openbullet.simulation.ControlScenario.Control;
import org.openbullet.simulation.ControlScenario.Health;
import org.openbullet.simulation.ControlScenario.Reading;

import static java.time.Duration.ZERO;
import static java.time.Duration.ofSeconds;
import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.simulation.ControlScenario.Health.*;
import static org.openbullet.simulation.SimulationResult.Verdict.*;

class TimelineSimulationTest {
    private final ControlSimulation simulation = new TimelineSimulation();

    private static Reading at(int second, Health health) {
        return new Reading(ofSeconds(second), health);
    }

    private static ControlScenario scenario(Reading... readings) {
        return new ControlScenario(Control.AUDIT_LOGGING, ofSeconds(10), ofSeconds(2), List.of(readings));
    }

    @ParameterizedTest
    @EnumSource(Control.class)
    void healthyControlsAreDeterministic(Control control) {
        var input = new ControlScenario(control, ofSeconds(10), ZERO, List.of(at(0, AVAILABLE)));
        var result = simulation.evaluate(input);
        assertEquals(new SimulationResult(control, ofSeconds(10), ZERO, ZERO, ZERO, ZERO), result);
        assertEquals(PASSED, result.verdict());
        assertEquals(result, simulation.evaluate(input));
    }

    @Test void noObservationsMeanUnknownForTheEntireHorizon() {
        var result = simulation.evaluate(scenario());
        assertEquals(ofSeconds(10), result.unknown());
        assertEquals(INCONCLUSIVE, result.verdict());
    }

    @Test void firstReadingDoesNotApplyRetroactively() {
        var result = simulation.evaluate(scenario(at(3, AVAILABLE)));
        assertEquals(ofSeconds(3), result.unknown());
        assertEquals(ofSeconds(7), result.available());
        assertEquals(INCONCLUSIVE, result.verdict());
    }

    @Test void repeatedReadingsDoNotSplitAnInterruption() {
        var result = simulation.evaluate(scenario(at(0, AVAILABLE), at(4, UNAVAILABLE),
                at(5, UNAVAILABLE), at(7, AVAILABLE)));
        assertEquals(ofSeconds(3), result.longestInterruption());
        assertEquals(FAILED, result.verdict());
    }

    @Test void separateInterruptionsCanEachReachTheLimit() {
        var result = simulation.evaluate(scenario(at(0, UNAVAILABLE), at(2, AVAILABLE), at(8, UNAVAILABLE)));
        assertEquals(ofSeconds(4), result.unavailable());
        assertEquals(ofSeconds(2), result.longestInterruption());
        assertEquals(PASSED, result.verdict());
    }

    @Test void unknownIntervalSeparatesConfirmedInterruptions() {
        var result = simulation.evaluate(scenario(at(0, UNAVAILABLE), at(2, UNKNOWN), at(8, UNAVAILABLE)));
        assertEquals(ofSeconds(2), result.longestInterruption());
        assertEquals(ofSeconds(6), result.unknown());
        assertEquals(INCONCLUSIVE, result.verdict());
    }

    @Test void confirmedFailureOutweighsUnknownTime() {
        var result = simulation.evaluate(scenario(at(7, UNAVAILABLE)));
        assertEquals(FAILED, result.verdict());
        assertEquals(ofSeconds(3), result.unavailable());
    }

    @Test void preservesNanosecondPrecisionForLargeHorizons() {
        var limit = ofSeconds(Long.MAX_VALUE);
        var input = new ControlScenario(Control.SERVICE_AVAILABILITY, limit.plusNanos(1), limit,
                List.of(at(0, UNAVAILABLE)));
        assertEquals(FAILED, simulation.evaluate(input).verdict());
    }

    @Test void scenarioOwnsAnImmutableSnapshot() {
        var source = new ArrayList<>(List.of(at(0, AVAILABLE)));
        var input = new ControlScenario(Control.RATE_LIMITING, ofSeconds(10), ZERO, source);
        source.clear();
        assertEquals(PASSED, simulation.evaluate(input).verdict());
        assertThrows(UnsupportedOperationException.class, () -> input.readings().clear());
    }

    @Test void rejectsAmbiguousOrOutOfRangeReadings() {
        assertThrows(IllegalArgumentException.class, () -> at(-1, AVAILABLE));
        assertThrows(IllegalArgumentException.class, () -> scenario(at(10, AVAILABLE)));
        assertThrows(IllegalArgumentException.class, () -> scenario(at(2, AVAILABLE), at(2, UNKNOWN)));
        assertThrows(IllegalArgumentException.class, () -> scenario(at(3, AVAILABLE), at(1, UNKNOWN)));
    }

    @Test void rejectsInvalidScenarioParameters() {
        assertThrows(NullPointerException.class, () -> at(0, null));
        assertThrows(NullPointerException.class, () -> new ControlScenario(null, ofSeconds(1), ZERO, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ControlScenario(Control.AUDIT_LOGGING, ZERO, ZERO, List.of()));
        assertThrows(IllegalArgumentException.class, () ->
                new ControlScenario(Control.AUDIT_LOGGING, ofSeconds(1), ofSeconds(-1), List.of()));
    }

    @Test void rejectsInconsistentResults() {
        assertThrows(IllegalArgumentException.class, () ->
                new SimulationResult(Control.AUDIT_LOGGING, ZERO, ofSeconds(1), ZERO, ofSeconds(2), ZERO));
        assertThrows(IllegalArgumentException.class, () ->
                new SimulationResult(Control.AUDIT_LOGGING, ZERO, ZERO, ZERO, ZERO, ZERO));
    }

    @Test void allFiveStepTimelinesMatchDiscreteReference() {
        for (int pattern = 0; pattern < 243; pattern++) {
            var changes = new ArrayList<Reading>();
            int code = pattern, up = 0, down = 0, run = 0, longest = 0;
            Health previous = UNKNOWN;
            for (int second = 0; second < 5; second++) {
                Health state = Health.values()[code % 3];
                code /= 3;
                if (state != previous) changes.add(at(second, state));
                previous = state;
                if (state == AVAILABLE) up++;
                if (state == UNAVAILABLE) down++;
                run = state == UNAVAILABLE ? run + 1 : 0;
                longest = Math.max(run, longest);
            }
            var input = new ControlScenario(Control.AUDIT_LOGGING, ofSeconds(5), ofSeconds(1), changes);
            assertEquals(new SimulationResult(input.control(), ofSeconds(up), ofSeconds(down),
                    ofSeconds(5 - up - down), ofSeconds(longest), ofSeconds(1)), simulation.evaluate(input),
                    "Pattern " + pattern);
        }
    }
}
