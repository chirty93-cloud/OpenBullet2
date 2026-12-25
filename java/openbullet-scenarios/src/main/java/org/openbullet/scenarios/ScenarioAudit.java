package org.openbullet.scenarios;

import org.openbullet.simulation.SimulationResult.Verdict;
import org.openbullet.simulation.TimelineSimulation;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Read-only audit of a snapshot of the names in the synthetic scenario library. */
public record ScenarioAudit(List<Entry> entries) {
    public enum Status { PASSED, FAILED, INCONCLUSIVE, UNSUPPORTED, INVALID_OR_UNREADABLE }

    public record Entry(String name, Status status, int version, int readings) {}

    public ScenarioAudit { entries = List.copyOf(entries); }

    public long count(Status status) {
        return entries.stream().filter(entry -> entry.status() == status).count();
    }

    public long readings() {
        return entries.stream().mapToLong(Entry::readings).sum();
    }

    public static ScenarioAudit inspect(ScenarioLibrary library, BooleanSupplier cancelled,
                                        IntConsumer progress) throws IOException {
        var names = library.names();
        var entries = new ArrayList<Entry>();
        var simulation = new TimelineSimulation();
        for (String name : names) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            try {
                var document = library.load(name);
                var input = document.scenario();
                Verdict verdict = simulation.evaluate(input).verdict();
                var status = switch (verdict) {
                    case PASSED -> Status.PASSED;
                    case FAILED -> Status.FAILED;
                    case INCONCLUSIVE -> Status.INCONCLUSIVE;
                };
                entries.add(new Entry(name, status, document.version(), input.readings().size()));
            } catch (ScenarioJson.UnsupportedVersion unsupported) {
                entries.add(new Entry(name, Status.UNSUPPORTED, 0, 0));
            } catch (IOException invalid) {
                entries.add(new Entry(name, Status.INVALID_OR_UNREADABLE, 0, 0));
            }
            progress.accept(entries.size());
        }
        return new ScenarioAudit(entries);
    }
}
