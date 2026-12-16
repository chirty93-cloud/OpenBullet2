package org.openbullet.rurilib.values;

import com.google.gson.Gson;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class ConversionContractTest {
    private record Contracts(int schemaVersion, List<SizeCase> sizes, List<TimeCase> times) {}

    private record SizeCase(String id, long bytes, boolean bits, boolean binary, int places, String expected) {
        DynamicTest test() {
            return dynamicTest(id, () ->
                    assertEquals(expected, SizeConverter.toReadableSize(bytes, bits, binary, places)));
        }
    }

    private record TimeCase(String id, String operation, JsonPrimitive input, JsonPrimitive expected) {
        DynamicTest test() {
            return dynamicTest(id, () -> {
                switch (operation) {
                    case "toSeconds" -> assertEquals(expected.getAsLong(),
                            TimeConverter.toSeconds(Instant.parse(input.getAsString())));
                    case "toMillis" -> assertEquals(expected.getAsLong(),
                            TimeConverter.toMillis(Instant.parse(input.getAsString())));
                    case "fromSeconds" -> assertEquals(Instant.parse(expected.getAsString()),
                            TimeConverter.fromSeconds(input.getAsLong()));
                    case "fromMillis" -> assertEquals(Instant.parse(expected.getAsString()),
                            TimeConverter.fromMillis(input.getAsLong()));
                    case "parseUtc" -> assertEquals(Instant.parse(expected.getAsString()),
                            TimeConverter.parseUtc(input.getAsString()));
                    case "formatUtc" -> assertEquals(expected.getAsString(),
                            TimeConverter.formatUtc(Instant.parse(input.getAsString())));
                    default -> throw new AssertionError("Unknown operation: " + operation);
                }
            });
        }
    }

    @TestFactory
    Stream<DynamicTest> referenceCases() throws IOException {
        var stream = Objects.requireNonNull(getClass().getResourceAsStream("/kontrakty.json"), "Missing contracts");
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            var contracts = new Gson().fromJson(reader, Contracts.class);
            assertEquals(1, contracts.schemaVersion());
            var tests = Stream.concat(contracts.sizes().stream().map(SizeCase::test),
                    contracts.times().stream().map(TimeCase::test)).toList();
            assertEquals(List.of("S01", "S02", "S03", "S04", "S05", "S06", "S07", "S08",
                                 "T01", "T02", "T03", "T04", "T05", "T06", "T07", "T08"),
                    tests.stream().map(DynamicTest::getDisplayName).sorted().toList());
            return tests.stream();
        }
    }
}
