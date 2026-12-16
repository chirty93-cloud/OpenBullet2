package org.openbullet.rurilib.values;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Semaphore;

/**
 * Interruptible, non-reentrant mutual exclusion per key within one locker.
 * Keys must retain stable equality and hash codes while in use.
 */
public final class KeyedLocker<K> {
    private static final class Entry {
        final Semaphore permit = new Semaphore(1, true);
        int users;
    }

    private final Map<K, Entry> entries = new HashMap<>();

    /** Mirrors the class name plus method name convention of AsyncLocker. */
    public static String methodKey(Class<?> type, String methodName) {
        return type.getName() + "." + Objects.requireNonNull(methodName);
    }

    /**
     * Waits for exclusive access. Use the result in try-with-resources.
     * Interrupting a waiter leaves the current holder's permit untouched.
     */
    public Lease acquire(K key) throws InterruptedException {
        Objects.requireNonNull(key);
        Entry entry;
        synchronized (entries) {
            entry = entries.computeIfAbsent(key, ignored -> new Entry());
            // Count waiters too, so a release cannot detach a lock still in use.
            entry.users++;
        }
        try {
            entry.permit.acquire();
        } catch (InterruptedException interrupted) {
            unregister(key, entry);
            throw interrupted;
        }
        return new Lease(key, entry);
    }

    private void unregister(K key, Entry entry) {
        synchronized (entries) {
            if (--entry.users == 0) {
                entries.remove(key);
            }
        }
    }

    /** Number of distinct keys with holders or waiters. */
    public int activeKeyCount() {
        synchronized (entries) {
            return entries.size();
        }
    }

    /** A single acquisition. Closing it more than once has no effect. */
    public final class Lease implements AutoCloseable {
        private final K key;
        private final Entry entry;
        private boolean closed;

        private Lease(K key, Entry entry) {
            this.key = key;
            this.entry = entry;
        }

        @Override
        public synchronized void close() {
            if (!closed) {
                closed = true;
                entry.permit.release();
                unregister(key, entry);
            }
        }
    }
}
