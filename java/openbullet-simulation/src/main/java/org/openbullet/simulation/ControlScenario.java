package org.openbullet.simulation;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Synthetic control health on [0, horizon). A reading holds until the next reading.
 * Time before the first reading is unknown. All offsets are relative to the scenario.
 */
public record ControlScenario(Control control, Duration horizon, Duration allowedInterruption,
                              List<Reading> readings) {
    public enum Control { ACCOUNT_LOCKOUT, RATE_LIMITING, AUDIT_LOGGING, SERVICE_AVAILABILITY }
    public enum Health { AVAILABLE, UNAVAILABLE, UNKNOWN }

    public record Reading(Duration offset, Health health) {
        public Reading {
            Objects.requireNonNull(health, "health");
            if (offset.isNegative()) throw new IllegalArgumentException("Negative offset");
        }
    }

    public ControlScenario {
        Objects.requireNonNull(control, "control");
        if (!horizon.isPositive()) throw new IllegalArgumentException("Horizon must be positive");
        if (allowedInterruption.isNegative()) throw new IllegalArgumentException("Negative interruption limit");
        readings = List.copyOf(readings);
        Duration previous = null;
        for (var reading : readings) {
            var offset = reading.offset();
            if (offset.compareTo(horizon) >= 0) throw new IllegalArgumentException("Reading outside scenario");
            if (previous != null && offset.compareTo(previous) <= 0)
                throw new IllegalArgumentException("Reading offsets must increase strictly");
            previous = offset;
        }
    }
}
