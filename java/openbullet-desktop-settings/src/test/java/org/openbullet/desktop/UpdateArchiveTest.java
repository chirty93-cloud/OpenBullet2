package org.openbullet.desktop;

import java.io.IOException;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.desktop.DesktopInstaller.*;
import static org.openbullet.desktop.UpdateArchive.*;

class UpdateArchiveTest {
    @TempDir Path root;
    final Plan plan = new Plan("0.1.3", "0.1.4", "a".repeat(64), "b".repeat(64));

    private Path session(String id) throws IOException {
        var path = Files.createDirectory(root.resolve(id));
        Files.writeString(path.resolve("plan"), plan.encode());
        return path;
    }

    @Test void historySurvivesDeletionAndCorruptEventsAreIsolated() throws Exception {
        var archive = new UpdateArchive(root);
        var dir = session("run-1");
        archive.record(dir, plan, Event.STARTED);
        Files.createFile(dir.resolve("finished"));
        archive.record(dir, plan, Event.INSTALLED);
        Files.writeString(root.resolve("history/bad.event"), "../forbidden");
        var entries = archive.list();
        assertEquals(2, entries.size());
        var installed = entries.stream().filter(Entry::available).findFirst().orElseThrow();
        archive.manage(installed, Action.REMOVE);
        assertFalse(Files.exists(dir));
        assertEquals(3, archive.list().size());
        assertTrue(archive.list().stream().noneMatch(Entry::available));
        assertThrows(IOException.class, () -> archive.manage(installed, Action.REMOVE));
    }

    @Test void protectsPendingAndUnfinishedBackupsEvenWithStaleSelection() throws Exception {
        var archive = new UpdateArchive(root);
        var dir = session("run-2");
        assertTrue(archive.list().isEmpty());
        Files.createFile(dir.resolve("finished"));
        var entry = archive.list().getFirst();
        assertEquals(Event.LEGACY, entry.event());
        for (String journal : new String[]{"pending.json", "pending-desktop"}) {
            Files.createFile(root.resolve(journal));
            assertThrows(IOException.class, () -> archive.manage(entry, Action.REMOVE));
            assertTrue(Files.exists(dir));
            Files.delete(root.resolve(journal));
        }
        Files.delete(dir.resolve("finished"));
        assertThrows(IOException.class, () -> archive.manage(entry, Action.REMOVE));
    }

    @Test void refusesUnrelatedLocationsAndChangedPlan() throws Exception {
        var archive = new UpdateArchive(root);
        var dir = session("run-3");
        Files.createFile(dir.resolve("finished"));
        var selected = archive.list().getFirst();
        Files.writeString(dir.resolve("plan"), plan.encode().replace("0.1.3", "0.1.2"));
        assertThrows(IOException.class, () -> archive.manage(selected, Action.REMOVE));
        assertThrows(IOException.class, () -> archive.record(root.resolve("../run-3"), plan, Event.FAILED));
        assertTrue(Files.exists(dir));
    }

    @Test void manualRollbackRequiresMatchingInstalledVersion() throws Exception {
        var machine = new DesktopInstallerTest.MachineStub();
        var pending = root.resolve("pending-desktop");
        assertThrows(IOException.class, () -> execute(pending, "run-4", plan, machine, Mode.REVERT));
        assertFalse(Files.exists(pending));
        assertEquals(0, machine.installs);
        machine.version = plan.next();
        assertEquals(Result.RESTORED, execute(pending, "run-4", plan, machine, Mode.REVERT));
        assertEquals(plan.previous(), machine.version);
        assertFalse(Files.exists(pending));
    }
}
