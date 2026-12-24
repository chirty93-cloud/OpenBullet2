package org.openbullet.scenarios;

import org.openbullet.simulation.ControlScenario;
import org.openbullet.simulation.ControlScenario.Health;
import org.openbullet.simulation.ControlScenario.Reading;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Editing operations preserve exact offsets and the immutable source document. */
public final class ScenarioTimeline {
    public record Segment(Duration start, Duration end, Health health, int readingIndex) {}

    private ScenarioTimeline() {}

    public static List<Segment> segments(ControlScenario scenario) {
        var spans = new ArrayList<Segment>();
        var rows = scenario.readings();
        var first = rows.isEmpty() ? scenario.horizon() : rows.getFirst().offset();
        if (!first.isZero()) spans.add(new Segment(Duration.ZERO, first, Health.UNKNOWN, -1));
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            var end = i + 1 == rows.size() ? scenario.horizon() : rows.get(i + 1).offset();
            spans.add(new Segment(row.offset(), end, row.health(), i));
        }
        return List.copyOf(spans);
    }

    /** -1 inserts a reading. Other indexes move or replace a reading. */
    public static ControlScenario edit(ControlScenario source, int index, Reading value) {
        var rows = new ArrayList<>(source.readings());
        if (index != -1) rows.remove(index);
        if (rows.size() >= ScenarioJson.MAX_READINGS) throw new IllegalArgumentException("Too many readings");
        int at = 0;
        while (at < rows.size() && rows.get(at).offset().compareTo(value.offset()) < 0) at++;
        rows.add(at, value);
        return copy(source, rows);
    }

    public static ControlScenario remove(ControlScenario source, int index) {
        var rows = new ArrayList<>(source.readings());
        rows.remove(index);
        return copy(source, rows);
    }

    private static ControlScenario copy(ControlScenario source, List<Reading> rows) {
        return new ControlScenario(source.control(), source.horizon(), source.allowedInterruption(), rows);
    }
}
