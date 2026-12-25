package org.openbullet.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

import static org.openbullet.desktop.E2ePerformance.Sample;

/** Pair repeated phases by position, including the expected outcome of each process. */
final class E2eComparison {
    private E2eComparison() {}

    static boolean compatible(List<Sample> current, List<Sample> previous) {
        if (current.isEmpty() || current.size() != previous.size()) return false;
        for (int i = 0; i < current.size(); i++) {
            var a = current.get(i);
            var b = previous.get(i);
            if (!a.phase().equals(b.phase()) || a.expected() != b.expected()) return false;
        }
        return true;
    }

    static boolean regression(long old, long now, long floor) {
        return old >= 0 && now - old >= floor && (now - old) * 5 >= old;
    }

    static long cpu(List<Sample> samples) {
        if (samples.isEmpty() || samples.stream().anyMatch(s -> s.cpu() < 0)) return -1;
        return samples.stream().mapToLong(Sample::cpu).sum();
    }

    static long peak(List<Sample> samples) {
        return samples.stream().mapToLong(Sample::peak).max().orElse(-1);
    }

    static String memory(long kib) {
        return kib < 0 ? "—" : Math.round(kib / 102.4) / 10.0 + " MiB";
    }

    static String cpuTime(long millis) {
        return millis < 0 ? "—" : millis + " ms";
    }

    static String describe(ResourceBundle texts, String baseline, List<Sample> previous, List<Sample> current) {
        if (!compatible(current, previous)) throw new IllegalArgumentException("Incompatible phase sequence");
        var flags = new ArrayList<String>();
        long before = 0, after = 0;
        for (int i = 0; i < previous.size(); i++) {
            var a = previous.get(i);
            var b = current.get(i);
            before += a.millis();
            after += b.millis();
            if (regression(a.millis(), b.millis(), 100))
                flags.add("#" + (i + 1) + " " + a.phase() + " " + change(a.millis(), b.millis()));
        }
        if (regression(before, after, 500)) flags.add(texts.getString("e2eDuration"));
        long cpuBefore = cpu(previous), cpuAfter = cpu(current);
        if (regression(cpuBefore, cpuAfter, 500)) flags.add("CPU");
        long ramBefore = peak(previous), ramAfter = peak(current);
        if (regression(ramBefore, ramAfter, 16384)) flags.add("RAM");
        return texts.getString("e2eBase").formatted(baseline, change(before, after),
                change(cpuBefore, cpuAfter), memory(ramBefore), memory(ramAfter)) + "\n"
                + (flags.isEmpty() ? texts.getString("e2eStable")
                : texts.getString("e2eRegression").formatted(String.join(", ", flags)));
    }

    private static String change(long old, long now) {
        if (old < 0 || now < 0) return "—";
        return old + " → " + now + " ms (" + (now >= old ? "+" : "") + (now - old) + " ms)";
    }
}
