package org.openbullet.rurilib.values;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.StringJoiner;

/**
 * Conversions for string lists and dictionaries. Scalar reads use only the first
 * element. Collection results are mutable and follow the input's iteration order.
 */
public final class StringCollections {
    private StringCollections() {}

    public static boolean toBoolean(List<String> values) {
        return !values.isEmpty() && ScalarParser.parseBoolean(values.getFirst());
    }

    public static int toInt(List<String> values) {
        return values.isEmpty() ? 0 : ScalarParser.parseInt(values.getFirst());
    }

    public static long toLong(List<String> values) {
        return values.isEmpty() ? 0L : ScalarParser.parseLong(values.getFirst());
    }

    public static float toFloat(List<String> values) {
        return values.isEmpty() ? 0.0f : ScalarParser.parseFloat(values.getFirst());
    }

    public static double toDouble(List<String> values) {
        return values.isEmpty() ? 0.0 : ScalarParser.parseDouble(values.getFirst());
    }

    public static byte[] toByteArray(List<String> values) {
        return values.isEmpty() ? new byte[0] : Utf8Converter.toByteArray(values.getFirst());
    }

    /** Display format only. Embedded delimiters are preserved verbatim. */
    public static String format(List<String> values) {
        var result = new StringJoiner(", ", "[", "]");
        for (String value : values) {
            result.add(Objects.toString(value, ""));
        }
        return result.toString();
    }

    /** Each distinct item becomes a key with an empty value. Duplicate keys are rejected. */
    public static SequencedMap<String, String> toDictionary(List<String> keys) {
        var result = LinkedHashMap.<String, String>newLinkedHashMap(keys.size());
        for (String key : keys) {
            if (result.putIfAbsent(key, "") != null) {
                throw new IllegalArgumentException("Dictionary keys must be unique");
            }
        }
        // The source checks uniqueness before rejecting null keys.
        if (result.containsKey(null)) {
            throw new NullPointerException("Dictionary keys cannot be null");
        }
        return result;
    }

    public static List<String> toList(Map<String, String> entries) {
        var result = new ArrayList<String>(entries.size());
        entries.forEach((key, value) -> result.add(pair(key, value)));
        return result;
    }

    public static String format(Map<String, String> entries) {
        var result = new StringJoiner(", ", "{", "}");
        entries.forEach((key, value) -> result.add("(" + pair(key, value) + ")"));
        return result.toString();
    }

    private static String pair(String key, String value) {
        return Objects.requireNonNull(key, "Dictionary keys cannot be null") + ", " + Objects.toString(value, "");
    }

    public static List<String> toList(String value) {
        var result = new ArrayList<String>(1);
        result.add(value);
        return result;
    }

    public static List<String> toList(boolean value) {
        return toList(ScalarConverter.format(value));
    }

    public static List<String> toList(long value) {
        return toList(ScalarConverter.format(value));
    }

    public static List<String> toList(float value) {
        return toList(ScalarConverter.format(value));
    }

    public static List<String> toList(double value) {
        return toList(ScalarConverter.format(value));
    }

    public static List<String> toList(byte[] bytes) {
        return toList(byteArrayLabel(bytes));
    }

    public static SequencedMap<String, String> toDictionary(String value) {
        var result = LinkedHashMap.<String, String>newLinkedHashMap(1);
        result.put(Objects.requireNonNull(value, "Dictionary keys cannot be null"), "");
        return result;
    }

    public static SequencedMap<String, String> toDictionary(boolean value) {
        return toDictionary(ScalarConverter.format(value));
    }

    public static SequencedMap<String, String> toDictionary(long value) {
        return toDictionary(ScalarConverter.format(value));
    }

    public static SequencedMap<String, String> toDictionary(float value) {
        return toDictionary(ScalarConverter.format(value));
    }

    public static SequencedMap<String, String> toDictionary(double value) {
        return toDictionary(ScalarConverter.format(value));
    }

    public static SequencedMap<String, String> toDictionary(byte[] bytes) {
        return toDictionary(byteArrayLabel(bytes));
    }

    // Both collection conversions call byte[].ToString() in .NET, not the UTF-8 decoder.
    private static String byteArrayLabel(byte[] bytes) {
        Objects.requireNonNull(bytes);
        return "System.Byte[]";
    }
}
