package org.openbullet.desktop;

import java.nio.file.Files;
import java.nio.file.Path;
import static org.openbullet.desktop.DesktopInstaller.*;

/** CI-only native lifecycle test, not packaged in the desktop JAR. */
public final class InstallerRehearsal {
    public static void main(String[] args) throws Exception {
        if (!"github-hosted".equals(System.getenv("DESKTOP_RUNNER_KIND"))
                || !"true".equals(System.getenv("GITHUB_ACTIONS"))) throw new IllegalStateException();
        var session = Files.createDirectory(Path.of(args[0]));
        var old = args[1];
        var next = args[2];
        var previous = Files.copy(Path.of(args[3]), Files.createDirectory(session.resolve(old))
                .resolve(UpdatePackages.name(old)));
        var candidate = Files.copy(Path.of(args[4]), Files.createDirectory(session.resolve(next))
                .resolve(UpdatePackages.name(next)));
        var plan = new Plan(old, next, UpdatePackages.digest(previous), UpdatePackages.digest(candidate));
        var pending = session.resolve("pending");
        var machine = new NativeMachine(session, image(), plan) {
            boolean injected;
            @Override String elevation() { return "/usr/bin/sudo"; }

            @Override public void check(String expected) throws Exception {
                super.check(expected);
                if (expected.equals(next)) {
                    var copy = session.resolve("image");
                    copyImage(image(), copy);
                    new NativeMachine(session, copy, plan).check(next);
                    injected = true;
                    throw new java.io.IOException("Injected failure after verifying rescue image");
                }
            }
        };
        if (execute(pending, "rehearsal", plan, machine, Mode.APPLY) != Result.RESTORED
                || !machine.injected || Files.exists(pending) || !machine.version().equals(old))
            throw new AssertionError("Java recovery failed");
    }
}
