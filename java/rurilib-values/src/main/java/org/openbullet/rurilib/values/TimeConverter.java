package org.openbullet.rurilib.values;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;

/** UTC conversions within the year range supported by .NET DateTime. */
public final class TimeConverter {
    private static final Instant MIN = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant END = Instant.parse("+10000-01-01T00:00:00Z");
    private static final DateTimeFormatter UTC = DateTimeFormatter
            .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)
            .withZone(ZoneOffset.UTC);

    private TimeConverter() {}

    // Duration division truncates toward zero, including fractions before the epoch.
    public static long toSeconds(Instant time) {
        return Duration.between(Instant.EPOCH, checked(time)).dividedBy(Duration.ofSeconds(1));
    }

    public static long toMillis(Instant time) {
        return Duration.between(Instant.EPOCH, checked(time)).dividedBy(Duration.ofMillis(1));
    }

    public static Instant fromSeconds(long seconds) {
        return checked(Instant.ofEpochSecond(seconds));
    }

    public static Instant fromMillis(long millis) {
        return checked(Instant.ofEpochMilli(millis));
    }

    /** Parses a UTC timestamp with exactly three fractional digits and a literal Z. */
    public static Instant parseUtc(String text) {
        return checked(UTC.parse(text, Instant::from));
    }

    public static String formatUtc(Instant time) {
        return UTC.format(checked(time));
    }

    private static Instant checked(Instant time) {
        if (time.isBefore(MIN) || !time.isBefore(END)) {
            throw new DateTimeException("Expected a UTC year between 1 and 9999");
        }
        return time;
    }
}
