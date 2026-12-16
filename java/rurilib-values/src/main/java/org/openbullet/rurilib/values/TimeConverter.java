package org.openbullet.rurilib.values;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.regex.Pattern;

/** UTC conversions within the year range supported by .NET DateTime. */
public final class TimeConverter {
    private static final Instant MIN = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant END = Instant.parse("+10000-01-01T00:00:00Z");
    private static final DateTimeFormatter UTC = DateTimeFormatter
            .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)
            .withZone(ZoneOffset.UTC);

    private static final Pattern ISO_FORMAT = Pattern.compile("yyyy-MM-ddTHH:mm:ss(?:[.](f{1,7}))?(Z|zzz)");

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

    /** ISO subset of .NET custom formats with an explicit UTC marker or numeric offset. */
    public static Instant parseUtc(String text, String format) {
        var match = ISO_FORMAT.matcher(format);
        if (!match.matches()) {
            throw new IllegalArgumentException("Unsupported timestamp format");
        }
        String fraction = match.group(1) == null ? "" : "." + "S".repeat(match.group(1).length());
        boolean utc = match.group(2).equals("Z");
        var parser = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss" + fraction
                        + (utc ? "'Z'" : "xxx"), Locale.ROOT)
                .withResolverStyle(ResolverStyle.STRICT);
        // Use the proleptic year and check both the local date and the resulting UTC date.
        var local = utc
                ? java.time.LocalDateTime.parse(text.strip(), parser).atOffset(ZoneOffset.UTC)
                : OffsetDateTime.parse(text.strip(), parser);
        if (local.getYear() < 1 || local.getYear() > 9999
                || Math.abs(local.getOffset().getTotalSeconds()) > 14 * 3600) {
            throw new DateTimeException("Timestamp outside .NET range");
        }
        return checked(local.toInstant());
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
