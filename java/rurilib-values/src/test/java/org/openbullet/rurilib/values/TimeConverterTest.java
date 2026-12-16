package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.format.DateTimeParseException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TimeConverterTest {
    @Test
    void truncatesNegativeFractionsTowardZero() {
        Instant before = Instant.EPOCH.minusSeconds(1).minusNanos(100);
        assertEquals(-1, TimeConverter.toSeconds(before));
        assertEquals(-1000, TimeConverter.toMillis(before));
    }

    @Test
    void keepsTheFinalTickInsideTheSupportedYearRange() {
        // Converting the duration through double can round this instant up to year 10000.
        var lastTick = Instant.parse("9999-12-31T23:59:59.9999999Z");
        assertEquals(253_402_300_799L, TimeConverter.toSeconds(lastTick));
        assertEquals(253_402_300_799_999L, TimeConverter.toMillis(lastTick));
        assertEquals("9999-12-31T23:59:59.999Z", TimeConverter.formatUtc(
                TimeConverter.fromMillis(TimeConverter.toMillis(lastTick))));
    }

    @Test
    void formatsLeapDayWithMillisecondPrecision() {
        var time = Instant.parse("2024-02-29T23:59:59.123456Z");
        assertEquals("2024-02-29T23:59:59.123Z", TimeConverter.formatUtc(time));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2023-02-29T00:00:00.000Z", "2024-02-29T00:00:00.000",
            "2024-02-29T00:00:00.000+01:00", "2024-02-29T00:00:00Z"})
    void rejectsInvalidDatesAndOtherFormats(String input) {
        assertThrows(DateTimeParseException.class, () -> TimeConverter.parseUtc(input));
    }

    @Test
    void respectsDateTimeBounds() {
        var first = Instant.parse("0001-01-01T00:00:00Z");
        var last = Instant.parse("9999-12-31T23:59:59.999Z");
        assertEquals(first, TimeConverter.fromSeconds(first.getEpochSecond()));
        assertEquals(last, TimeConverter.fromMillis(last.toEpochMilli()));
        assertThrows(DateTimeException.class, () -> TimeConverter.fromSeconds(first.getEpochSecond() - 1));
        assertThrows(DateTimeException.class, () -> TimeConverter.fromMillis(last.toEpochMilli() + 1));
        assertThrows(DateTimeException.class, () -> TimeConverter.formatUtc(Instant.MIN));
    }

    @Test
    void parsesExplicitDotNetFormatsAndNormalizesOffsets() {
        assertEquals(Instant.EPOCH, TimeConverter.parseUtc(" 1970-01-01T00:00:00Z ", "yyyy-MM-ddTHH:mm:ssZ"));
        assertEquals(Instant.parse("2024-02-28T22:30:00.1234567Z"),
                TimeConverter.parseUtc("2024-02-29T01:00:00.1234567+02:30", "yyyy-MM-ddTHH:mm:ss.fffffffzzz"));
        assertEquals(Instant.parse("2020-04-18T00:00:00Z"),
                TimeConverter.parseUtc("2020-04-18T00:00:00.000Z", "yyyy-MM-ddTHH:mm:ss.fffZ"));
    }

    @Test
    void rejectsInvalidFormatsOffsetsAndUtcOverflow() {
        String format = "yyyy-MM-ddTHH:mm:sszzz";
        assertThrows(DateTimeException.class, () -> TimeConverter.parseUtc("0001-01-01T00:00:00+01:00", format));
        assertThrows(DateTimeException.class, () -> TimeConverter.parseUtc("2024-03-01T00:00:00+14:01", format));
        assertThrows(DateTimeException.class, () -> TimeConverter.parseUtc("2024-03-01T00:00:00Z", format));
        assertThrows(DateTimeException.class, () -> TimeConverter.parseUtc("2024-03-01T00:00:00.1Z",
                "yyyy-MM-ddTHH:mm:ss.fffZ"));
        assertThrows(IllegalArgumentException.class, () -> TimeConverter.parseUtc("2024", "yyyy"));
    }
}
