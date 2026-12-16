package org.openbullet.rurilib.values;

import java.time.Duration;
import java.util.StringJoiner;

/** English duration labels matching the .NET TimeSpan extensions. */
public final class DurationExtensions {
    private static final Duration MAX = Duration.ofSeconds(Long.MAX_VALUE / 10_000_000,
            Long.MAX_VALUE % 10_000_000 * 100);
    private static final Duration MIN = MAX.negated().minusNanos(100);

    private DurationExtensions() {}

    /** Round whole days divided by 365.25 to the nearest year, retaining negative zero. */
    public static String toReadableAgeString(Duration span) {
        long days = wholeSeconds(span) / 86_400;
        // The divisor 1461 is odd, so an exact half year is impossible for whole days.
        long years = (Math.abs(days) * 4 + 730) / 1461;
        return (days < 0 ? "-" : "") + years;
    }

    /** Ignore fractional seconds and give each nonzero component its own sign. */
    public static String toReadableString(Duration span) {
        long seconds = wholeSeconds(span);
        if (span.equals(MIN)) throw new ArithmeticException("TimeSpan magnitude overflows");
        var parts = new StringJoiner(", ").setEmptyValue("0 seconds");
        append(parts, seconds / 86_400, "day");
        append(parts, seconds / 3600 % 24, "hour");
        append(parts, seconds / 60 % 60, "minute");
        append(parts, seconds % 60, "second");
        return parts.toString();
    }

    private static long wholeSeconds(Duration span) {
        if (span.compareTo(MIN) < 0 || span.compareTo(MAX) > 0) {
            throw new ArithmeticException("Outside TimeSpan range");
        }
        // Duration stores a negative fraction as a floor second plus positive nanos.
        return span.getSeconds() + (span.isNegative() && span.getNano() != 0 ? 1 : 0);
    }

    private static void append(StringJoiner parts, long amount, String unit) {
        if (amount != 0) parts.add(amount + " " + unit + (amount == 1 ? "" : "s"));
    }
}
