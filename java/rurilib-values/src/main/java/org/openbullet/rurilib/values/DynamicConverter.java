package org.openbullet.rurilib.values;

import java.util.List;
import java.util.Map;

/** Dispatches boxed values to the same conversions as the statically typed API. */
public final class DynamicConverter {
    private DynamicConverter() {}

    public static boolean toBoolean(Object value) {
        return switch (value) {
            case Boolean x -> x;
            case Integer x -> ScalarConverter.toBoolean(x);
            case Long x -> ScalarConverter.toBoolean(x);
            case Float x -> ScalarConverter.toBoolean(x);
            case Double x -> ScalarConverter.toBoolean(x);
            case String x -> ScalarParser.parseBoolean(x);
            case byte[] x -> PrimitiveConverter.toBoolean(x);
            case List<?> x -> StringCollections.toBoolean(strings(x));
            case null, default -> throw new IllegalArgumentException("Unsupported conversion to boolean");
        };
    }

    public static int toInt(Object value) {
        return switch (value) {
            case Boolean x -> ScalarConverter.toInt(x);
            case Integer x -> x;
            case Long x -> ScalarConverter.toInt(x);
            case Float x -> ScalarConverter.toInt(x);
            case Double x -> ScalarConverter.toInt(x);
            case String x -> ScalarParser.parseInt(x);
            case byte[] x -> PrimitiveConverter.toInt(x);
            case List<?> x -> StringCollections.toInt(strings(x));
            case null, default -> throw new IllegalArgumentException("Unsupported conversion to int");
        };
    }

    public static long toLong(Object value) {
        return switch (value) {
            case Boolean x -> ScalarConverter.toLong(x);
            case Integer x -> ScalarConverter.toLong(x);
            case Long x -> x;
            case Float x -> ScalarConverter.toLong(x);
            case Double x -> ScalarConverter.toLong(x);
            case String x -> ScalarParser.parseLong(x);
            case byte[] x -> PrimitiveConverter.toLong(x);
            case List<?> x -> StringCollections.toLong(strings(x));
            case null, default -> throw new IllegalArgumentException("Unsupported conversion to long");
        };
    }

    public static float toFloat(Object value) {
        return switch (value) {
            case Boolean x -> ScalarConverter.toFloat(x);
            case Integer x -> ScalarConverter.toFloat(x);
            case Long x -> ScalarConverter.toFloat(x);
            case Float x -> x;
            case Double x -> ScalarConverter.toFloat(x);
            case String x -> ScalarParser.parseFloat(x);
            case byte[] x -> PrimitiveConverter.toFloat(x);
            case List<?> x -> StringCollections.toFloat(strings(x));
            case null, default -> throw new IllegalArgumentException("Unsupported conversion to float");
        };
    }

    public static double toDouble(Object value) {
        return switch (value) {
            case Boolean x -> ScalarConverter.toDouble(x);
            case Integer x -> ScalarConverter.toDouble(x);
            case Long x -> ScalarConverter.toDouble(x);
            case Float x -> ScalarConverter.toDouble(x);
            case Double x -> x;
            case String x -> ScalarParser.parseDouble(x);
            case byte[] x -> PrimitiveConverter.toDouble(x);
            case List<?> x -> StringCollections.toDouble(strings(x));
            case null, default -> throw new IllegalArgumentException("Unsupported conversion to double");
        };
    }

    public static String format(Object value) {
        return switch (value) {
            case Boolean x -> ScalarConverter.format(x);
            case Integer x -> ScalarConverter.format(x);
            case Long x -> ScalarConverter.format(x);
            case Float x -> ScalarConverter.format(x);
            case Double x -> ScalarConverter.format(x);
            case String x -> x;
            case byte[] x -> Utf8Converter.fromByteArray(x);
            case List<?> x -> StringCollections.format(strings(x));
            case Map<?, ?> x -> StringCollections.format(dictionary(x));
            case null, default -> throw new IllegalArgumentException("Unsupported conversion to String");
        };
    }

    public static byte[] toByteArray(Object value) {
        return switch (value) {
            case Boolean x -> PrimitiveConverter.toByteArray(x);
            case Integer x -> PrimitiveConverter.toByteArray(x);
            case Long x -> PrimitiveConverter.toByteArray(x);
            case Float x -> PrimitiveConverter.toByteArray(x);
            case Double x -> PrimitiveConverter.toByteArray(x);
            case String x -> Utf8Converter.toByteArray(x);
            case byte[] x -> x;
            case List<?> x -> StringCollections.toByteArray(strings(x));
            case null, default -> throw new IllegalArgumentException("Unsupported conversion to byte[]");
        };
    }

    public static List<String> toList(Object value) {
        return switch (value) {
            case Boolean x -> StringCollections.toList(x);
            case Integer x -> StringCollections.toList(x);
            case Long x -> StringCollections.toList(x);
            case Float x -> StringCollections.toList(x);
            case Double x -> StringCollections.toList(x);
            case String x -> StringCollections.toList(x);
            case byte[] x -> StringCollections.toList(x);
            case List<?> x -> strings(x);
            case Map<?, ?> x -> StringCollections.toList(dictionary(x));
            case null, default -> throw new IllegalArgumentException("Unsupported conversion to List<String>");
        };
    }

    public static Map<String, String> toDictionary(Object value) {
        return switch (value) {
            case Boolean x -> StringCollections.toDictionary(x);
            case Integer x -> StringCollections.toDictionary(x);
            case Long x -> StringCollections.toDictionary(x);
            case Float x -> StringCollections.toDictionary(x);
            case Double x -> StringCollections.toDictionary(x);
            case String x -> StringCollections.toDictionary(x);
            case byte[] x -> StringCollections.toDictionary(x);
            case List<?> x -> StringCollections.toDictionary(strings(x));
            case Map<?, ?> x -> dictionary(x);
            case null, default -> throw new IllegalArgumentException("Unsupported conversion to Map<String, String>");
        };
    }

    // Check erased element types before returning the original collection.
    @SuppressWarnings("unchecked")
    private static List<String> strings(List<?> list) {
        for (var item : list) checkString(item);
        return (List<String>) list;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> dictionary(Map<?, ?> map) {
        map.forEach((key, value) -> {
            if (key == null) throw new IllegalArgumentException("Null dictionary key");
            checkString(key);
            checkString(value);
        });
        return (Map<String, String>) map;
    }

    private static void checkString(Object item) {
        if (item != null && !(item instanceof String)) {
            throw new IllegalArgumentException("Expected a string collection");
        }
    }
}
