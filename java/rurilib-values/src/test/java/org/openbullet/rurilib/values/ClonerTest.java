package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ClonerTest {
    private static class Node {
        private String name;
        private Node child;
    }

    private static final class Leaf extends Node {
        private byte[] bytes;
    }

    private record Sample(String name, List<byte[]> data) {}

    @Test
    void deepClonesNestedObjectLikeTheOriginalDotNetTest() {
        var root = new Node();
        root.name = "root";
        root.child = new Node();
        root.child.name = "child";

        var copy = Cloner.clone(root);
        assertNotSame(root, copy);
        assertEquals(root.name, copy.name);
        assertNotSame(root.child, copy.child);
        assertEquals(root.child.name, copy.child.name);
        assertNull(copy.child.child);
        copy.child.name = "changed";
        assertEquals("child", root.child.name);
    }

    @Test
    void preservesRuntimeTypeAndInheritedFields() {
        var leaf = new Leaf();
        leaf.bytes = new byte[]{1};
        Node node = leaf;
        node.name = "leaf";
        Node copy = Cloner.clone(node);
        assertEquals("leaf", copy.name);
        assertNotSame(leaf.bytes, assertInstanceOf(Leaf.class, copy).bytes);
    }

    @Test
    void copiesEachOccurrenceAndPreservesNullElements() {
        var node = new Node();
        var list = new ArrayList<Node>();
        list.add(node);
        list.add(null);
        list.add(node);
        var copy = Cloner.clone(list);
        assertNotSame(node, copy.getFirst());
        assertNotSame(copy.getFirst(), copy.getLast());
        assertNull(copy.get(1));
    }

    @Test
    void reconstructsRecordsWithNestedImmutableCollectionsAndMutableArrays() {
        var sample = new Sample("data", List.of(new byte[]{1, 2}));
        var copy = Cloner.clone(Map.of("key", sample)).get("key");
        assertNotSame(sample, copy);
        assertEquals("data", copy.name());
        assertArrayEquals(new byte[]{1, 2}, copy.data().getFirst());
        copy.data().getFirst()[0] = 9;
        assertEquals(1, sample.data().getFirst()[0]);
    }

    @Test
    void retainsDictionaryOrderAndCopiesMultidimensionalArrays() {
        var source = new LinkedHashMap<String, int[][]>();
        source.put("z", new int[][]{{1, 2}, null});
        source.put("a", null);
        var copy = Cloner.clone(source);
        assertEquals(List.of("z", "a"), List.copyOf(copy.keySet()));
        assertNull(copy.get("a"));
        assertNull(copy.get("z")[1]);
        copy.get("z")[0][0] = 7;
        assertEquals(1, source.get("z")[0][0]);
    }

    @Test
    void integratesWithLazyCollectionCopies() {
        var node = new Node();
        var values = CollectionExtensions.copyElements(List.of(node), Cloner::clone);
        node.name = "updated";
        var first = values.iterator().next();
        assertEquals("updated", first.name);
        assertNotSame(first, values.iterator().next());
    }

    @Test
    void rejectsNullRootsAndIndirectCycles() {
        assertThrows(IllegalArgumentException.class, () -> Cloner.clone(null));
        var node = new Node();
        node.child = new Node();
        node.child.child = node;
        assertThrows(IllegalArgumentException.class, () -> Cloner.clone(node));
        var list = new ArrayList<Object>();
        list.add(list);
        assertThrows(IllegalArgumentException.class, () -> Cloner.clone(list));
    }

    @Test
    void rejectsExcessiveDepth() {
        var root = new Node();
        var cursor = root;
        for (int i = 1; i < 64; i++) cursor = cursor.child = new Node();
        assertNotSame(root, Cloner.clone(root));
        cursor.child = new Node();
        assertThrows(IllegalArgumentException.class, () -> Cloner.clone(root));
    }

    @Test
    void rejectsUnsupportedDataInsteadOfSharingMutableReferences() {
        assertThrows(IllegalArgumentException.class, () -> Cloner.clone(Map.of(1, "x")));
        assertThrows(IllegalArgumentException.class, () -> Cloner.clone(List.of(new StringBuilder())));
    }
}
