package org.openbullet.rurilib.values;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.function.UnaryOperator;
import java.util.random.RandomGenerator;

/** Traversal and copying of local collections in encounter order. */
public final class CollectionExtensions {
    private CollectionExtensions() {}

    /**
     * Exposes the remaining elements of one cursor. All traversals share its position,
     * including after early termination. The caller retains ownership of the source.
     */
    public static <T> Iterable<T> toIterable(Iterator<? extends T> cursor) {
        Objects.requireNonNull(cursor);
        return () -> copyingIterator(cursor, UnaryOperator.identity());
    }

    /**
     * Copies each non-null value on next(), once per occurrence and traversal.
     * Each traversal asks the source for an iterator. The copier determines copy depth.
     */
    public static <T> Iterable<T> copyElements(Iterable<? extends T> source, UnaryOperator<T> copier) {
        Objects.requireNonNull(source);
        Objects.requireNonNull(copier);
        return () -> copyingIterator(source.iterator(), copier);
    }

    private static <T> Iterator<T> copyingIterator(Iterator<? extends T> cursor, UnaryOperator<T> copier) {
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return cursor.hasNext();
            }

            @Override
            public T next() {
                T value = cursor.next();
                return value == null ? null : copier.apply(value);
            }
        };
    }

    /** Eager, mutable copy. Use UnaryOperator.identity() only for immutable elements. */
    public static <T> List<T> copyList(List<? extends T> source, UnaryOperator<T> copier) {
        var result = new ArrayList<T>(source.size());
        copyElements(source, copier).forEach(result::add);
        return result;
    }

    /** Eager, mutable copy with the same string keys. The copier determines value depth. */
    public static <T> SequencedMap<String, T> copyDictionary(Map<String, ? extends T> source,
                                                            UnaryOperator<T> copier) {
        Objects.requireNonNull(copier);
        var result = LinkedHashMap.<String, T>newLinkedHashMap(source.size());
        source.forEach((key, value) -> result.put(Objects.requireNonNull(key, "Dictionary keys cannot be null"),
                value == null ? null : copier.apply(value)));
        return result;
    }

    public static void shuffle(List<?> values) {
        Collections.shuffle(values);
    }

    /** Shuffles in place, using the JDK default generator when none is supplied. */
    public static void shuffle(List<?> values, RandomGenerator generator) {
        if (generator == null) {
            shuffle(values);
        } else {
            Collections.shuffle(values, generator);
        }
    }
}
