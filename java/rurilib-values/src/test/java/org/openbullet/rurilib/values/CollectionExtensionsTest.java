package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.UnaryOperator;
import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CollectionExtensionsTest {
    private static <T> List<T> collect(Iterable<T> input) {
        var result = new ArrayList<T>();
        input.forEach(result::add);
        return result;
    }

    @Test
    void resumesTheSameCursorAfterEarlyExit() {
        var source = List.of(1, 2, 3, 4).iterator();
        assertEquals(1, source.next());
        var remaining = CollectionExtensions.toIterable(source);
        assertEquals(2, remaining.iterator().next());
        assertEquals(List.of(3, 4), collect(remaining));
        assertTrue(collect(remaining).isEmpty());
        assertFalse(source.hasNext());
    }

    @Test
    void traversalsSharePositionAndPreserveNulls() {
        var source = Arrays.asList("a", null, "b");
        var remaining = CollectionExtensions.toIterable(source.iterator());
        var one = remaining.iterator();
        var two = remaining.iterator();
        assertEquals("a", one.next());
        assertEquals(Arrays.asList(null, "b"), collectFrom(two));
        assertThrows(NoSuchElementException.class, one::next);
    }

    private static <T> List<T> collectFrom(Iterator<T> iterator) {
        var result = new ArrayList<T>();
        iterator.forEachRemaining(result::add);
        return result;
    }

    @Test
    void iteratorCannotRemoveFromTheSource() {
        var source = new ArrayList<>(List.of("a", "b"));
        var iterator = CollectionExtensions.toIterable(source.iterator()).iterator();
        iterator.next();
        assertThrows(UnsupportedOperationException.class, iterator::remove);
        assertEquals(List.of("a", "b"), source);
    }

    @Test
    void copyingIsDeferredUntilNextAndSkipsNulls() {
        var calls = new ArrayList<String>();
        var source = new ArrayList<>(Arrays.asList("a", null, "b"));
        var lazy = CollectionExtensions.copyElements(source, item -> {
            calls.add(item);
            return item;
        });
        source.add("c");
        var iterator = lazy.iterator();
        assertTrue(iterator.hasNext());
        assertTrue(iterator.hasNext());
        assertTrue(calls.isEmpty());
        assertEquals("a", iterator.next());
        assertEquals(List.of("a"), calls);
        assertEquals(Arrays.asList(null, "b", "c"), collectFrom(iterator));
        assertEquals(List.of("a", "b", "c"), calls);
    }

    @Test
    void copyingDoesNotReadPastTheRequestedPrefix() {
        var source = List.of(1, 2, 3).iterator();
        var copies = CollectionExtensions.copyElements(CollectionExtensions.toIterable(source), UnaryOperator.identity());
        assertEquals(1, copies.iterator().next());
        assertEquals(2, source.next());
        assertEquals(List.of(3), collect(copies));
        assertTrue(collect(copies).isEmpty());
    }

    @Test
    void exceptionsAreRaisedAtTheFailingElement() {
        var failure = new IllegalStateException("Cannot copy the second element");
        var lazy = CollectionExtensions.copyElements(List.of(1, 2), item -> {
            if (item == 2) {
                throw failure;
            }
            return item;
        });
        var iterator = lazy.iterator();
        assertEquals(1, iterator.next());
        assertTrue(iterator.hasNext());
        assertSame(failure, assertThrows(IllegalStateException.class, iterator::next));
    }

    @Test
    void repeatedReferencesAndTraversalsCreateIndependentCopies() {
        var original = new byte[]{1, 2};
        var copies = CollectionExtensions.copyElements(List.of(original, original), byte[]::clone);
        original[0] = 3;
        var first = collect(copies);
        first.getFirst()[0] = 9;
        assertArrayEquals(new byte[]{3, 2}, first.getLast());
        assertArrayEquals(new byte[]{3, 2}, original);
        original[0] = 4;
        var second = collect(copies);
        assertArrayEquals(new byte[]{4, 2}, second.getFirst());
        assertNotSame(first.getLast(), second.getLast());
        assertArrayEquals(new byte[]{3, 2}, first.getLast());
    }

    @Test
    void nestedDictionaryCopiesPreserveOrderAndDetachValues() {
        var shared = new ArrayList<>(List.of("x"));
        Map<String, List<String>> source = new LinkedHashMap<>();
        source.put("z", shared);
        source.put("a", null);
        source.put("b", shared);
        var copy = CollectionExtensions.copyDictionary(source,
                value -> CollectionExtensions.copyList(value, UnaryOperator.identity()));
        assertEquals(source, copy);
        assertEquals(List.of("z", "a", "b"), new ArrayList<>(copy.keySet()));
        copy.get("z").add("edit");
        copy.remove("a");
        shared.clear();
        assertEquals(List.of("x", "edit"), copy.get("z"));
        assertEquals(List.of("x"), copy.get("b"));
        assertTrue(source.containsKey("a"));
        assertTrue(source.get("z").isEmpty());
    }

    @Test
    void emptyCopiesRemainMutableAndIndependent() {
        var list = CollectionExtensions.copyList(List.<String>of(), UnaryOperator.identity());
        var dictionary = CollectionExtensions.copyDictionary(Map.<String, String>of(), UnaryOperator.identity());
        list.add("first");
        dictionary.put("first", "value");
        assertEquals("value", dictionary.get(list.getFirst()));
    }

    @Test
    void rejectsNullKeysAndMissingCopyStrategies() {
        Map<String, String> invalid = new LinkedHashMap<>();
        invalid.put(null, "v");
        assertThrows(NullPointerException.class,
                () -> CollectionExtensions.copyDictionary(invalid, UnaryOperator.identity()));
        assertThrows(NullPointerException.class, () -> CollectionExtensions.copyElements(List.of(), null));
        assertThrows(NullPointerException.class, () -> CollectionExtensions.copyDictionary(Map.of(), null));
        assertThrows(NullPointerException.class, () -> CollectionExtensions.toIterable(null));
    }

    @Test
    void shuffleUsesTheSameBoundsAndSwapOrderAsDotNet() {
        var values = new LinkedList<>(List.of("a", "b", "c", "d", "e", "f"));
        var bounds = new ArrayList<Integer>();
        var draws = List.of(2, 0, 3, 1, 0).iterator();
        RandomGenerator generator = new RandomGenerator() {
            @Override
            public int nextInt(int bound) {
                bounds.add(bound);
                return draws.next();
            }

            @Override
            public long nextLong() {
                throw new AssertionError("Expected bounded draws");
            }
        };
        CollectionExtensions.shuffle(values, generator);
        assertEquals(List.of(6, 5, 4, 3, 2), bounds);
        assertEquals(List.of("f", "e", "b", "d", "a", "c"), values);
    }

    @Test
    void defaultShufflePreservesDuplicatesAndNulls() {
        var values = new ArrayList<>(Arrays.asList("a", "a", null, "b"));
        CollectionExtensions.shuffle(values);
        assertEquals(4, values.size());
        assertTrue(values.remove(null));
        values.sort(String::compareTo);
        assertEquals(List.of("a", "a", "b"), values);
        CollectionExtensions.shuffle(List.of(), null);
        CollectionExtensions.shuffle(List.of(1));
    }
}
