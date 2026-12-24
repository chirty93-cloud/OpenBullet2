package org.openbullet.desktop;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.desktop.UpdateStorage.*;

class UpdateStorageTest {
    @TempDir Path root;

    private Path backup(int n, int age, String version) throws Exception {
        var dir = Files.createDirectory(root.resolve("run-" + n));
        var plan = new DesktopInstaller.Plan("0.1.1", version, "1".repeat(64), "2".repeat(64));
        Files.writeString(dir.resolve("plan"), plan.encode());
        var marker = Files.createFile(dir.resolve("finished"));
        Files.setLastModifiedTime(marker, FileTime.from(Instant.now().minus(age, ChronoUnit.DAYS)));
        return dir;
    }

    @Test void optInProtectsNewestAndLastMatchingVersion() throws Exception {
        var store = new UpdateStorage(root);
        var old = backup(1, 120, "0.1.2");
        var matching = backup(2, 110, "0.1.3");
        var latest = backup(3, 100, "0.1.4");
        var unfinished = Files.createDirectory(root.resolve("run-4"));
        store.maintain("0.1.3");
        assertTrue(Files.exists(old));
        var policy = new Policy(true, 1, 90, 1024);
        var preview = store.preview(policy, "0.1.3", Instant.now());
        assertEquals(1, preview.expired().size());
        assertEquals(size(old), preview.bytes());
        store.saveAndPrune(policy, preview, "0.1.3");
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(matching) && Files.exists(latest) && Files.exists(unfinished));
        assertEquals(policy, store.policy());
        var next = backup(5, 1, "0.1.3");
        store.maintain("0.1.3");
        assertFalse(Files.exists(matching) || Files.exists(latest));
        assertTrue(Files.exists(next));
        assertEquals(3, new UpdateArchive(root).list().stream()
                .filter(row -> row.event() == UpdateArchive.Event.REMOVED).count());
    }

    @Test void sizeAndAgeAreIndependentAndOldestGoesFirst() throws Exception {
        var store = new UpdateStorage(root);
        var old = backup(1, 12, "0.1.3");
        var recent = backup(2, 2, "0.1.4");
        Files.write(old.resolve("package"), new byte[(int) MIB]);
        assertEquals(size(old) + size(recent), store.usage().total());
        var age = store.preview(new Policy(true, 10, 7, 100), null, Instant.now());
        var quota = store.preview(new Policy(true, 10, 100, 1), null, Instant.now());
        assertEquals(age, quota);
        assertEquals("run-1", quota.expired().getFirst().id());
        assertThrows(FileSystemException.class, () -> requireSpace(root, Long.MAX_VALUE / 2));
    }

    @Test void stalePreviewAndRecoveryBlockDeletion() throws Exception {
        var store = new UpdateStorage(root);
        var first = backup(1, 50, "0.1.2");
        backup(2, 10, "0.1.4");
        var policy = new Policy(true, 1, 90, 1024);
        var preview = store.preview(policy, null, Instant.now());
        Files.writeString(first.resolve("new"), "changed");
        assertThrows(IOException.class, () -> store.saveAndPrune(policy, preview, null));
        Files.createFile(root.resolve("pending-desktop"));
        assertThrows(IOException.class, () -> store.saveAndPrune(policy, store.preview(policy, null, Instant.now()), null));
        assertFalse(store.policy().enabled());
        assertTrue(Files.exists(first));
    }

    @Test void corruptPolicyFailsClosed() throws Exception {
        var first = backup(1, 150, "0.1.3");
        backup(2, 1, "0.1.4");
        Files.writeString(root.resolve("retention"), "true 0 0 0");
        assertThrows(IllegalArgumentException.class, () -> new UpdateStorage(root).maintain(null));
        assertTrue(Files.exists(first));
    }
}
