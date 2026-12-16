package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(15)
class FileLockerTest {
    @Test
    void aliasesShareAHandleWithoutCreatingTheFile(@TempDir Path temp) {
        Path file = temp.resolve("data.txt");
        var handle = FileLocker.getHandle(file);
        assertSame(handle, FileLocker.getHandle(temp.resolve("sub/../data.txt")));
        assertSame(handle, FileLocker.getHandle(file.toAbsolutePath()));
        assertFalse(Files.exists(file));
        assertThrows(NullPointerException.class, () -> FileLocker.getHandle(null));
    }

    @Test
    void concurrentLookupsReturnTheSameLiveHandle(@TempDir Path temp) throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<FileLocker>> lookups = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                lookups.add(pool.submit(() -> {
                    start.await();
                    return FileLocker.getHandle(temp.resolve("shared"));
                }));
            }
            start.countDown();
            var expected = lookups.getFirst().get(5, TimeUnit.SECONDS);
            for (var lookup : lookups) {
                assertSame(expected, lookup.get(5, TimeUnit.SECONDS));
            }
        }
    }

    private static KeyedLocker<Path>.Lease enter(FileLocker handle, boolean write) throws InterruptedException {
        return write ? handle.enterWriteLock() : handle.enterReadLock();
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void sameFileSerializesEveryPairOfOperations(boolean firstWrite, boolean secondWrite,
                                                @TempDir Path temp) throws Exception {
        var handle = FileLocker.getHandle(temp.resolve("shared"));
        var started = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Boolean> waiting;
            try (var first = enter(handle, firstWrite)) {
                waiting = pool.submit(() -> {
                    started.countDown();
                    var alias = FileLocker.getHandle(temp.resolve("sub/../shared"));
                    try (var second = enter(alias, secondWrite)) {
                        return true;
                    }
                });
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> waiting.get(75, TimeUnit.MILLISECONDS));
            }
            assertTrue(waiting.get(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void independentFilesCanBeLockedAtOnce(@TempDir Path temp) throws Exception {
        var a = FileLocker.getHandle(temp.resolve("a"));
        var b = FileLocker.getHandle(temp.resolve("b"));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor(); var first = a.enterWriteLock()) {
            var other = pool.submit(() -> {
                try (var second = b.enterWriteLock()) {
                    return true;
                }
            });
            assertTrue(other.get(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void failedOperationReleasesThePermit(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("missing.txt");
        var handle = FileLocker.getHandle(file);
        assertThrows(IOException.class, () -> {
            try (var lease = handle.enterReadLock()) {
                Files.readString(file);
            }
        });
        try (var lease = handle.enterWriteLock()) {
            Files.writeString(file, "ok");
        }
        try (var lease = handle.enterReadLock()) {
            assertEquals("ok", Files.readString(file));
        }
    }

    @Test
    void concurrentReadModifyWritePreservesEveryUpdate(@TempDir Path temp) throws Exception {
        Path file = Files.writeString(temp.resolve("counter"), "0");
        var start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Void>> updates = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                Path candidate = i % 2 == 0 ? file : temp.resolve("./counter");
                updates.add(pool.submit(() -> {
                    start.await();
                    try (var lease = FileLocker.getHandle(candidate).enterWriteLock()) {
                        int previous = Integer.parseInt(Files.readString(file));
                        Files.writeString(file, Integer.toString(previous + 1));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (var update : updates) {
                update.get(10, TimeUnit.SECONDS);
            }
        }
        assertEquals("64", Files.readString(file));
    }
}
