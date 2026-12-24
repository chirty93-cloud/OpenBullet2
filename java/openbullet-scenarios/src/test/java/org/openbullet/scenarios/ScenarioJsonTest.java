package org.openbullet.scenarios;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openbullet.simulation.ControlScenario;
import org.openbullet.simulation.ControlScenario.*;
import org.openbullet.simulation.TimelineSimulation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScenarioJsonTest {
    @TempDir Path root;
    private static final String V1 = """
            {"schemaVersion":1,"control":"AUDIT_LOGGING","horizonSeconds":10,
             "allowedInterruptionSeconds":1,"readings":[{"health":"AVAILABLE","offsetSeconds":0}]}
            """;

    @Test void upgradesV1WithoutChangingInput() throws Exception {
        var input = Files.writeString(root.resolve("źródło.json"), V1);
        var target = root.resolve("nowy.json");
        var old = ScenarioStore.read(input);
        assertEquals(1, old.version());
        ScenarioStore.saveAs(target, old.scenario());
        var current = ScenarioStore.read(target);
        assertEquals(2, current.version());
        assertEquals(old.scenario(), current.scenario());
        assertEquals(V1, Files.readString(input));
        assertEquals(ScenarioJson.encode(current.scenario()), Files.readString(target));
    }

    @Test void exactRoundTripIncludesNanosecondsAndAllControls() throws Exception {
        for (var control : Control.values()) {
            var scenario = new ControlScenario(control, Duration.ofSeconds(Long.MAX_VALUE, 999999999),
                    Duration.ofNanos(1), List.of(new Reading(Duration.ZERO, Health.UNKNOWN),
                    new Reading(Duration.ofNanos(1), Health.UNAVAILABLE), new Reading(Duration.ofNanos(2), Health.AVAILABLE)));
            var copy = ScenarioJson.decode(ScenarioJson.encode(scenario)).scenario();
            assertEquals(scenario, copy);
            var simulation = new TimelineSimulation();
            assertEquals(simulation.evaluate(scenario), simulation.evaluate(copy));
        }
    }

    @Test void unsupportedVersionIsDistinct() {
        assertThrows(ScenarioJson.UnsupportedVersion.class, () -> ScenarioJson.decode(V1.replace("Version\":1", "Version\":3")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"schemaVersion\":1,", "\"extra\":1,", "\"control\":\"AUDIT_LOGGING\",", "\"name\":null,"})
    void rejectsUnknownOrDuplicateFields(String extra) {
        assertThrows(IOException.class, () -> ScenarioJson.decode("{" + extra + V1.substring(1)));
    }

    @Test void rejectsInvalidSchemaAndTimeline() {
        for (var invalid : List.of(V1 + "{}", V1.replace("Version\":1", "Version\":2"),
                V1.replace("Seconds\":10", "Seconds\":\"10\""), V1.replace("AVAILABLE", "OTHER"),
                V1.replace("offsetSeconds\":0", "offsetSeconds\":10"), V1.replace("offsetSeconds\":0", "offsetSeconds\":0.1"),
                V1.replace("\"health\":\"AVAILABLE\",", ""), V1.replace("health", "extra"),
                V1.replace("\"health\"", "\"health\":\"UNKNOWN\",\"health\""))) {
            assertThrows(IOException.class, () -> ScenarioJson.decode(invalid), invalid);
        }
    }

    @Test void validatesPrecisionAndBounds() {
        for (String value : List.of("-1", "1.0000000001", "1e2", "01", "1,5", "9223372036854775808"))
            assertThrows(IllegalArgumentException.class, () -> ScenarioJson.seconds(value));
    }

    @Test void invalidBytesAndOversizedFilesFail() throws Exception {
        var path = root.resolve("input.json");
        Files.write(path, new byte[]{(byte) 0xff});
        assertThrows(IOException.class, () -> ScenarioStore.read(path));
        Files.write(path, new byte[1_048_577]);
        assertThrows(IOException.class, () -> ScenarioStore.read(path));
    }

    @Test void existingFileRemainsUntouched() throws Exception {
        var path = Files.writeString(root.resolve("original.json"), "original");
        assertThrows(java.nio.file.FileAlreadyExistsException.class,
                () -> ScenarioStore.saveAs(path, ScenarioJson.decode(V1).scenario()));
        assertEquals("original", Files.readString(path));
        try (var files = Files.list(root)) {
            assertEquals(1, files.count());
        }
    }

    @Test void examplesKeepExpectedVerdictsAfterUpgrade() throws Exception {
        var simulation = new TimelineSimulation();
        var passed = ScenarioStore.read(Path.of("examples/audit-v1.json"));
        var failed = ScenarioStore.read(Path.of("examples/service-v2.json"));
        assertEquals(org.openbullet.simulation.SimulationResult.Verdict.PASSED, simulation.evaluate(passed.scenario()).verdict());
        assertEquals(org.openbullet.simulation.SimulationResult.Verdict.FAILED, simulation.evaluate(failed.scenario()).verdict());
        assertEquals(passed.scenario(), ScenarioJson.decode(ScenarioJson.encode(passed.scenario())).scenario());
    }

    @Test void readingLimitIsInclusiveForBothDirections() throws Exception {
        var rows = java.util.stream.IntStream.range(0, ScenarioJson.MAX_READINGS + 1)
                .mapToObj(i -> new Reading(Duration.ofSeconds(i), Health.UNKNOWN)).toList();
        var maximum = new ControlScenario(Control.AUDIT_LOGGING, Duration.ofHours(2), Duration.ZERO,
                rows.subList(0, ScenarioJson.MAX_READINGS));
        var target = root.resolve("maximum.json");
        ScenarioStore.saveAs(target, maximum);
        assertEquals(maximum, ScenarioStore.read(target).scenario());
        var oversized = new ControlScenario(maximum.control(), maximum.horizon(), Duration.ZERO, rows);
        assertThrows(IllegalArgumentException.class, () -> ScenarioJson.encode(oversized));
        var document = com.google.gson.JsonParser.parseString(ScenarioJson.encode(maximum)).getAsJsonObject();
        var array = document.getAsJsonArray("readings");
        array.add(com.google.gson.JsonParser.parseString("{\"offsetSeconds\":\"4096\",\"health\":\"UNKNOWN\"}"));
        assertThrows(IOException.class, () -> ScenarioJson.decode(document.toString()));
    }
}
