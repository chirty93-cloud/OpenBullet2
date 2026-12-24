package org.openbullet.desktop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.desktop.DesktopInstaller.*;

class DesktopInstallerTest {
    @TempDir Path temp;
    final Plan plan = new Plan("0.1.2", "0.1.3", "a".repeat(64), "b".repeat(64));

    static class MachineStub implements Machine {
        String version = "0.1.2";
        int installs;
        boolean fail;
        @Override public String version() { return version; }
        @Override public void check(String expected) throws IOException {
            if (!expected.equals(version) || fail && version.equals("0.1.3")) throw new IOException();
        }
        @Override public void change(String version, boolean remove) {
            this.version = remove ? null : version;
            installs++;
        }
    }

    @Test void healthyUpgradeClearsJournal() throws Exception {
        var pending = temp.resolve("pending");
        var machine = new MachineStub();
        assertEquals(Result.INSTALLED, execute(pending, "run-1", plan, machine, Mode.APPLY));
        assertEquals(plan.next(), machine.version);
        assertFalse(Files.exists(pending));
    }

    @Test void failedHealthCheckRollsBack() throws Exception {
        var machine = new MachineStub();
        machine.fail = true;
        assertEquals(Result.RESTORED, execute(temp.resolve("pending"), "run-1", plan, machine, Mode.APPLY));
        assertEquals(plan.previous(), machine.version);
    }

    @Test void interruptedRecoveryRequiresSamePlanAndKnownVersion() throws Exception {
        Path pending = Files.writeString(temp.resolve("pending"), "run-1\n" + plan.encode());
        var machine = new MachineStub();
        machine.version = "1.0.0";
        assertThrows(IOException.class, () -> execute(pending, "run-1", plan, machine, Mode.RECOVER));
        machine.version = null;
        assertThrows(IOException.class, () -> execute(pending, "run-2", plan, machine, Mode.RECOVER));
        assertThrows(IOException.class, () -> execute(pending, "run-1", plan, machine, Mode.APPLY));
        assertEquals(0, machine.installs);
        assertEquals(Result.RESTORED, execute(pending, "run-1", plan, machine, Mode.RECOVER));
        assertFalse(Files.exists(pending));
    }

    @Test void refusesUntrustedUrlsAndDowngrades() {
        assertTrue(UpdatePackages.allowed(URI.create("https://release-assets.githubusercontent.com/download")));
        for (String url : new String[]{"http://github.com/x", "https://github.com.invalid/",
                "https://user@github.com/", "https://127.0.0.1/", "https://github.com:123/"})
            assertFalse(UpdatePackages.allowed(URI.create(url)));
        assertThrows(IllegalArgumentException.class, () -> UpdatePackages.name("../1.2.3"));
        assertThrows(IllegalArgumentException.class, () -> new Plan("2.0.0", "1.2.3", plan.oldHash(), plan.newHash()));
    }

    @Test void boundedStreamingAndProgress() throws Exception {
        var values = new ArrayList<Double>();
        var bytes = new byte[150000];
        UpdatePackages.transfer(new ByteArrayInputStream(bytes), temp.resolve("ok"), bytes.length,
                bytes.length, values::add);
        assertTrue(values.size() >= 3);
        assertEquals(1.0, values.getLast());
        assertThrows(IOException.class, () -> UpdatePackages.transfer(new ByteArrayInputStream(bytes),
                temp.resolve("large"), -1, 1024, values::add));
        assertThrows(IOException.class, () -> UpdatePackages.transfer(new ByteArrayInputStream(bytes),
                temp.resolve("partial"), 150001, 150001, values::add));
        assertThrows(FileAlreadyExistsException.class, () -> UpdatePackages.transfer(new ByteArrayInputStream(bytes),
                temp.resolve("ok"), bytes.length, bytes.length, values::add));
    }
}
