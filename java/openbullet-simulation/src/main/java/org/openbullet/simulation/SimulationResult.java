package org.openbullet.simulation;

import java.time.Duration;
import java.util.Objects;

/** Time spent in each state and the longest confirmed continuous interruption. */
public record SimulationResult(ControlScenario.Control control, Duration available, Duration unavailable,
                               Duration unknown, Duration longestInterruption, Duration allowedInterruption) {
    public enum Verdict { PASSED, FAILED, INCONCLUSIVE }

    public SimulationResult {
        Objects.requireNonNull(control, "control");
        if (available.isNegative() || unavailable.isNegative() || unknown.isNegative()
                || longestInterruption.isNegative() || allowedInterruption.isNegative())
            throw new IllegalArgumentException("Negative duration");
        if (longestInterruption.compareTo(unavailable) > 0 || unavailable.isZero() != longestInterruption.isZero())
            throw new IllegalArgumentException("Inconsistent interruption duration");
        if (available.plus(unavailable).plus(unknown).isZero())
            throw new IllegalArgumentException("Empty result");
    }

    /** Equality is within the limit. Missing observations cannot mask a confirmed failure. */
    public Verdict verdict() {
        if (longestInterruption.compareTo(allowedInterruption) > 0) return Verdict.FAILED;
        return unknown.isZero() ? Verdict.PASSED : Verdict.INCONCLUSIVE;
    }
}
