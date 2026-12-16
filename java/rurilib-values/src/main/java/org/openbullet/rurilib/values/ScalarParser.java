package org.openbullet.rurilib.values;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Invariant decimal syntax shared by the en-US and pl-PL migration targets. */
public final class ScalarParser {
    private static final Pattern BOOLEAN = Pattern.compile("[\\s\\x00]*+(true|false)[\\s\\x00]*+",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern INTEGER = Pattern.compile("\\s*+([+-]?[0-9]++)\\s*+\\x00*+");
    private static final Pattern SPECIAL = Pattern.compile("\\s*+([+-]?)(NaN|Infinity)\\s*+",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);

    // NumberStyles.Any permits grouping only before the decimal point. The currency
    // symbol of InvariantCulture is U+00A4. Sign and currency may also follow the value.
    private static final Pattern DECIMAL = Pattern.compile(
            "\\s*+([+\\-(¤\\s]*+)"
            + "([0-9][0-9,]*+(?:\\.[0-9]*+)?|\\.[0-9]++)"
            + "([eE][+-]?[0-9]++)?"
            + "([+\\-)¤\\s]*+)\\x00*+");

    private ScalarParser() {}

    public static boolean parseBoolean(String text) {
        Matcher match = BOOLEAN.matcher(text);
        if (!match.matches()) {
            throw new IllegalArgumentException("Expected True or False");
        }
        return Boolean.parseBoolean(match.group(1));
    }

    public static int parseInt(String text) {
        return Math.toIntExact(parseLong(text));
    }

    public static long parseLong(String text) {
        Matcher match = INTEGER.matcher(text);
        if (!match.matches()) {
            throw new NumberFormatException("Invalid signed decimal integer");
        }
        try {
            return Long.parseLong(text, match.start(1), match.end(1), 10);
        } catch (NumberFormatException overflow) {
            throw new ArithmeticException("Value outside signed 64-bit range");
        }
    }

    public static float parseFloat(String text) {
        return Float.parseFloat(normalizeDecimal(text));
    }

    public static double parseDouble(String text) {
        return Double.parseDouble(normalizeDecimal(text));
    }

    private static String normalizeDecimal(String text) {
        Matcher match = DECIMAL.matcher(text);
        if (!match.matches()) {
            Matcher special = SPECIAL.matcher(text);
            if (special.matches()) {
                return special.group(2).equalsIgnoreCase("NaN") ? "NaN" : special.group(1) + "Infinity";
            }
            throw new NumberFormatException("Invalid floating-point number");
        }

        String prefix = match.group(1);
        String suffix = match.group(4);
        String markers = prefix + suffix;
        if (markers.indexOf('¤') != markers.lastIndexOf('¤')) {
            throw new NumberFormatException("Repeated currency symbol");
        }
        // Whitespace between a leading sign and the digits requires a preceding currency symbol.
        if (prefix.length() > 1 && prefix.charAt(0) != '¤' && prefix.charAt(1) != '¤') {
            throw new NumberFormatException("Invalid whitespace after sign");
        }
        String signs = prefix.replace("¤", "").strip() + suffix.replace("¤", "").strip();
        String sign = switch (signs) {
            case "", "+" -> "";
            case "-", "()" -> "-";
            default -> throw new NumberFormatException("Invalid sign or parentheses");
        };
        String exponent = match.group(3);
        return sign + match.group(2).replace(",", "") + (exponent == null ? "" : exponent);
    }
}
