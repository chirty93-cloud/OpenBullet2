package org.openbullet.rurilib.values;

import java.lang.reflect.Array;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Deep copies trusted, acyclic data objects. Constructors must be free of side effects. */
public final class Cloner {
    private static final Set<Class<?>> VALUES = Set.of(String.class, Boolean.class, Character.class,
            Byte.class, Short.class, Integer.class, Long.class, Float.class, Double.class,
            BigDecimal.class, BigInteger.class, Instant.class, UUID.class);

    private final IdentityHashMap<Object, Boolean> path = new IdentityHashMap<>();

    private Cloner() {}

    /**
     * Copies each occurrence independently. Supports arrays, standard lists and string-keyed
     * maps, records and simple application classes with a no-arg constructor and writable fields.
     * @throws IllegalArgumentException for null roots, cycles, excessive depth or unsupported types
     */
    @SuppressWarnings("unchecked")
    public static <T> T clone(T source) {
        if (source == null) throw new IllegalArgumentException("The cloned object cannot be null");
        try {
            return (T) source.getClass().cast(new Cloner().copy(source));
        } catch (ReflectiveOperationException ex) {
            throw new IllegalArgumentException("Cannot construct or access the data object", ex);
        }
    }

    private Object copy(Object source) throws ReflectiveOperationException {
        if (source == null || source instanceof Enum<?> || VALUES.contains(source.getClass())) return source;
        // Only ancestors count as cycles. Sibling references must produce independent copies.
        if (path.put(source, true) != null) throw new IllegalArgumentException("Cyclic object graph");
        if (path.size() > 64) throw new IllegalArgumentException("Copy depth exceeds 64");
        try {
            Class<?> type = source.getClass();
            if (type.isArray()) return copyArray(source, type.componentType());
            if (source instanceof List<?> list) return copyList(list);
            if (source instanceof Map<?, ?> map) return copyMap(map);
            if (type.getClassLoader() == null) throw unsupported(type);
            return type.isRecord() ? copyRecord(source, type) : copyFields(source, type);
        } finally {
            path.remove(source);
        }
    }

    private Object copyArray(Object source, Class<?> component) throws ReflectiveOperationException {
        int length = Array.getLength(source);
        Object result = Array.newInstance(component, length);
        if (component.isPrimitive()) {
            System.arraycopy(source, 0, result, 0, length);
        } else {
            for (int i = 0; i < length; i++) Array.set(result, i, copy(Array.get(source, i)));
        }
        return result;
    }

    private List<?> copyList(List<?> source) throws ReflectiveOperationException {
        Class<?> type = source.getClass();
        List<Object> result = type == LinkedList.class ? new LinkedList<>() : new ArrayList<>(source.size());
        for (Object value : source) result.add(copy(value));
        if (type == result.getClass()) return result;
        if (type == List.of().getClass() || type == List.of(1).getClass()) return List.copyOf(result);
        throw unsupported(type);
    }

    private Map<?, ?> copyMap(Map<?, ?> source) throws ReflectiveOperationException {
        Class<?> type = source.getClass();
        Map<String, Object> result = type == HashMap.class ? new HashMap<>() : new LinkedHashMap<>();
        for (var entry : source.entrySet()) {
            if (!(entry.getKey() instanceof String key)) throw unsupported(type);
            result.put(key, copy(entry.getValue()));
        }
        if (type == result.getClass()) return result;
        if (type == Map.of().getClass() || type == Map.of("k", 1).getClass()) return Map.copyOf(result);
        throw unsupported(type);
    }

    private Object copyRecord(Object source, Class<?> type) throws ReflectiveOperationException {
        var components = type.getRecordComponents();
        var signature = new Class<?>[components.length];
        var arguments = new Object[components.length];
        for (int i = 0; i < components.length; i++) {
            signature[i] = components[i].getType();
            var accessor = components[i].getAccessor();
            if (!accessor.trySetAccessible()) throw unsupported(type);
            arguments[i] = copy(accessor.invoke(source));
        }
        var constructor = type.getDeclaredConstructor(signature);
        if (!constructor.trySetAccessible()) throw unsupported(type);
        return constructor.newInstance(arguments);
    }

    private Object copyFields(Object source, Class<?> type) throws ReflectiveOperationException {
        var constructor = type.getDeclaredConstructor();
        if (!constructor.trySetAccessible()) throw unsupported(type);
        Object result = constructor.newInstance();
        for (Class<?> base = type; base != Object.class; base = base.getSuperclass()) {
            if (base.getClassLoader() == null) throw unsupported(base);
            for (var field : base.getDeclaredFields()) {
                int flags = field.getModifiers();
                if (Modifier.isStatic(flags)) continue;
                if (Modifier.isFinal(flags) || field.isSynthetic() || !field.trySetAccessible()) {
                    throw unsupported(base);
                }
                field.set(result, copy(field.get(source)));
            }
        }
        return result;
    }

    private static IllegalArgumentException unsupported(Class<?> type) {
        return new IllegalArgumentException("Unsupported data type: " + type.getName());
    }
}
