package org.openbullet.simulation;

import java.time.Duration;
import org.openbullet.simulation.ControlScenario.Health;

/** Deterministic, linear-time evaluation without a wall clock or external services. */
public final class TimelineSimulation implements ControlSimulation {
    @Override public SimulationResult evaluate(ControlScenario scenario) {
        var readings = scenario.readings();
        Duration unknown = readings.isEmpty() ? scenario.horizon() : readings.getFirst().offset();
        Duration available = Duration.ZERO;
        Duration unavailable = Duration.ZERO;
        Duration current = Duration.ZERO;
        Duration longest = Duration.ZERO;
        for (int i = 0; i < readings.size(); i++) {
            var reading = readings.get(i);
            var end = i + 1 == readings.size() ? scenario.horizon() : readings.get(i + 1).offset();
            var span = end.minus(reading.offset());
            if (reading.health() != Health.UNAVAILABLE) current = Duration.ZERO;
            switch (reading.health()) {
                case AVAILABLE -> available = available.plus(span);
                case UNKNOWN -> unknown = unknown.plus(span);
                case UNAVAILABLE -> {
                    unavailable = unavailable.plus(span);
                    current = current.plus(span);
                    if (current.compareTo(longest) > 0) longest = current;
                }
            }
        }
        return new SimulationResult(scenario.control(), available, unavailable, unknown,
                longest, scenario.allowedInterruption());
    }
}
