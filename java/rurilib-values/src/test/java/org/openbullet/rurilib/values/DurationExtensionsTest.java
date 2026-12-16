package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DurationExtensionsTest {
    @Test
    void joinsNonzeroComponentsWithSingularAndPluralLabels() {
        assertEquals("1 day, 2 hours, 1 second", DurationExtensions.toReadableString(Duration.ofSeconds(93_601)));
        assertEquals("1 hour, 2 minutes", DurationExtensions.toReadableString(Duration.ofMinutes(62)));
    }

    @Test
    void truncatesNegativeFractionsTowardZero() {
        assertEquals("0 seconds", DurationExtensions.toReadableString(Duration.ofNanos(-100)));
        assertEquals("-1 minutes, -1 seconds", DurationExtensions.toReadableString(Duration.ofMillis(-61_999)));
    }

    @Test
    void roundsYearsOnlyAfterDiscardingPartialDays() {
        assertEquals("0", DurationExtensions.toReadableAgeString(Duration.ofHours(183 * 24 - 1)));
        assertEquals("1", DurationExtensions.toReadableAgeString(Duration.ofDays(183)));
        assertEquals("-0", DurationExtensions.toReadableAgeString(Duration.ofDays(-1)));
        assertEquals("-2", DurationExtensions.toReadableAgeString(Duration.ofDays(-548)));
    }

    @Test
    void matchesTimeSpanBoundsAndMagnitudeOverflow() {
        var max = Duration.ofSeconds(922_337_203_685L, 477_580_700);
        var min = max.negated().minusNanos(100);
        assertEquals("10675199 days, 2 hours, 48 minutes, 5 seconds", DurationExtensions.toReadableString(max));
        assertEquals("-29227", DurationExtensions.toReadableAgeString(min));
        assertThrows(ArithmeticException.class, () -> DurationExtensions.toReadableString(min));
        assertThrows(ArithmeticException.class, () -> DurationExtensions.toReadableAgeString(max.plusNanos(100)));
    }
}
