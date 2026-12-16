package org.openbullet.rurilib.values;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Coordinates callers in this JVM by absolute normalized path. Both readers and
 * writers are exclusive, matching the single read permit in the .NET implementation.
 * Does not open files, resolve links or acquire operating-system locks.
 */
public final class FileLocker {
    private static final KeyedLocker<Path> LOCKS = new KeyedLocker<>();
    private static final Map<Path, WeakReference<FileLocker>> HANDLES = new WeakHashMap<>();
    private final Path path;

    private FileLocker(Path path) {
        this.path = path;
    }

    /** Reuses live handles without retaining every path ever requested. */
    public static FileLocker getHandle(Path file) {
        Path key = file.toAbsolutePath().normalize();
        synchronized (HANDLES) {
            var reference = HANDLES.get(key);
            FileLocker handle = reference == null ? null : reference.get();
            if (handle == null) {
                // WeakHashMap keeps the original key on replacement. Install the
                // exact key held by the new handle so it stays live with the handle.
                HANDLES.remove(key);
                handle = new FileLocker(key);
                HANDLES.put(key, new WeakReference<>(handle));
            }
            return handle;
        }
    }

    public KeyedLocker<Path>.Lease enterReadLock() throws InterruptedException {
        return LOCKS.acquire(path);
    }

    public KeyedLocker<Path>.Lease enterWriteLock() throws InterruptedException {
        return LOCKS.acquire(path);
    }
}
