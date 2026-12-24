package org.openbullet.simulation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.openbullet.simulation.ControlScenario.Health.*;

/** Align relative clocks on the common prefix. Index zero is the comparison baseline. */
public final class ParallelSimulation {
    private ParallelSimulation() {}

    public record Comparison(Duration observed, Duration gain, Duration loss) {
        public Optional<BigDecimal> deltaPoints() {
            return percent(gain.minus(loss), observed);
        }
    }

    public record Track(ControlScenario window, SimulationResult result, Comparison comparison) {}

    public record Summary(Duration horizon, List<Track> tracks, Duration allAvailable,
                          Duration anyUnavailable, Duration unresolved) {
        public Summary { tracks = List.copyOf(tracks); }
    }

    public static Optional<BigDecimal> percent(Duration part, Duration total) {
        if (total.isZero()) return Optional.empty();
        return Optional.of(seconds(part).movePointRight(2).divide(seconds(total), 2, RoundingMode.HALF_UP));
    }

    private static BigDecimal seconds(Duration time) {
        return BigDecimal.valueOf(time.getSeconds()).add(BigDecimal.valueOf(time.getNano(), 9));
    }

    private static final class Cursor {
        final ControlScenario window;
        int next;
        ControlScenario.Health state = UNKNOWN;
        Duration observed = Duration.ZERO, gain = Duration.ZERO, loss = Duration.ZERO;

        Cursor(ControlScenario input, Duration end) {
            window = new ControlScenario(input.control(), end, input.allowedInterruption(),
                    input.readings().stream().takeWhile(r -> r.offset().compareTo(end) < 0).toList());
        }

        Duration advance(Duration time) {
            var rows = window.readings();
            if (next < rows.size() && rows.get(next).offset().equals(time)) state = rows.get(next++).health();
            return next < rows.size() ? rows.get(next).offset() : window.horizon();
        }

        void compare(ControlScenario.Health baseline, Duration span) {
            if (baseline == UNKNOWN || state == UNKNOWN) return;
            observed = observed.plus(span);
            if (baseline != state) {
                if (state == AVAILABLE) gain = gain.plus(span);
                else loss = loss.plus(span);
            }
        }
    }

    public static Summary evaluate(List<ControlScenario> inputs) {
        var sources = List.copyOf(inputs);
        if (sources.size() < 2) throw new IllegalArgumentException("Select at least two scenarios");
        var end = sources.stream().map(ControlScenario::horizon).min(Duration::compareTo).orElseThrow();
        var cursors = sources.stream().map(input -> new Cursor(input, end)).toList();
        Duration up = Duration.ZERO, down = Duration.ZERO, time = Duration.ZERO;
        while (time.compareTo(end) < 0) {
            Duration next = end;
            boolean unavailable = false, missing = false;
            for (var cursor : cursors) {
                var boundary = cursor.advance(time);
                if (boundary.compareTo(next) < 0) next = boundary;
                unavailable |= cursor.state == UNAVAILABLE;
                missing |= cursor.state == UNKNOWN;
            }
            var span = next.minus(time);
            if (unavailable) down = down.plus(span);
            else if (!missing) up = up.plus(span);
            for (var cursor : cursors) cursor.compare(cursors.getFirst().state, span);
            time = next;
        }
        var engine = new TimelineSimulation();
        var tracks = new ArrayList<Track>();
        for (var c : cursors) tracks.add(new Track(c.window, engine.evaluate(c.window),
                new Comparison(c.observed, c.gain, c.loss)));
        return new Summary(end, tracks, up, down, end.minus(up).minus(down));
    }
}
