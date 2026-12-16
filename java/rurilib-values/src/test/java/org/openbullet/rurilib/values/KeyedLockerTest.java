package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(15)
class KeyedLockerTest {
    private final KeyedLocker<String> locker = new KeyedLocker<>();

    @Test
    void methodKeysUseQualifiedNames() {
        assertEquals(KeyedLockerTest.class.getName() + ".read", KeyedLocker.methodKey(KeyedLockerTest.class, "read"));
        assertThrows(NullPointerException.class, () -> KeyedLocker.methodKey(null, "read"));
        assertThrows(NullPointerException.class, () -> KeyedLocker.methodKey(KeyedLockerTest.class, null));
        assertThrows(NullPointerException.class, () -> locker.acquire(null));
        assertEquals(0, locker.activeKeyCount());
    }

    @Test
    void unrelatedKeysAndSeparateLockersAreIndependent() throws InterruptedException {
        var other = new KeyedLocker<String>();
        try (var left = locker.acquire("a"); var right = locker.acquire("b"); var separate = other.acquire("a")) {
            assertEquals(2, locker.activeKeyCount());
            assertEquals(1, other.activeKeyCount());
        }
        assertEquals(0, locker.activeKeyCount());
        assertEquals(0, other.activeKeyCount());
    }

    @Test
    void closingAnOldLeaseTwiceCannotReleaseTheNewHolder() throws Exception {
        String key = KeyedLocker.methodKey(KeyedLockerTest.class, "write");
        var old = locker.acquire(key);
        old.close();
        var started = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var current = locker.acquire(key);
            try (current) {
                old.close();
                var waiting = pool.submit(() -> {
                    started.countDown();
                    try (var lease = locker.acquire(new String(key))) {
                        return true;
                    }
                });
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> waiting.get(75, TimeUnit.MILLISECONDS));
                current.close();
                assertTrue(waiting.get(5, TimeUnit.SECONDS));
            }
        }
        assertEquals(0, locker.activeKeyCount());
    }

    @Test
    void interruptionDoesNotCreateAnIdleEntry() throws Exception {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var interrupted = pool.submit(() -> {
                Thread.currentThread().interrupt();
                assertThrows(InterruptedException.class, () -> locker.acquire("new"));
                return true;
            });
            assertTrue(interrupted.get(5, TimeUnit.SECONDS));
        }
        assertEquals(0, locker.activeKeyCount());
    }

    @Test
    void interruptedWaiterDoesNotReleaseTheOwnerOrBlockTheNextWaiter() throws Exception {
        var started = new CountDownLatch(1);
        var cancelled = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var owner = locker.acquire("shared");
            try (owner) {
                var waiter = pool.submit(() -> {
                    started.countDown();
                    assertThrows(InterruptedException.class, () -> locker.acquire("shared"));
                    cancelled.countDown();
                });
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertTrue(waiter.cancel(true));
                assertTrue(cancelled.await(5, TimeUnit.SECONDS));
                assertEquals(1, locker.activeKeyCount());
                var next = pool.submit(() -> {
                    try (var lease = locker.acquire("shared")) {
                        return true;
                    }
                });
                assertThrows(TimeoutException.class, () -> next.get(75, TimeUnit.MILLISECONDS));
                owner.close();
                assertTrue(next.get(5, TimeUnit.SECONDS));
            }
        }
        assertEquals(0, locker.activeKeyCount());
    }

    @Test
    void releasesIdleEntriesAfterManyDistinctKeys() throws InterruptedException {
        for (int i = 0; i < 1000; i++) {
            try (var lease = locker.acquire("key-" + i)) {
                assertEquals(1, locker.activeKeyCount());
            }
        }
        assertEquals(0, locker.activeKeyCount());
    }
}
