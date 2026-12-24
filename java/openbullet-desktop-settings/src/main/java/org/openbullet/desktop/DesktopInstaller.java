package org.openbullet.desktop;

import java.io.IOException;
import java.nio.file.*;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;
import static org.openbullet.desktop.UpdatePackages.WINDOWS;

/** Runs in a private copy of the old application, outside both the install and profile trees. */
final class DesktopInstaller {
    static final String NAME = "OpenBulletDesktop";
    static final Path ROOT = Path.of(System.getProperty("user.home"), ".openbullet-desktop-update");
    static final Path PENDING = ROOT.resolve("pending-desktop");
    static final Path KEY = ROOT.resolve("desktop.gpg");

    record Plan(String previous, String next, String oldHash, String newHash) {
        Plan {
            if (Arrays.compare(DesktopUpdates.parts(previous), DesktopUpdates.parts(next)) >= 0
                    || !oldHash.matches("[0-9a-f]{64}") || !newHash.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Invalid update plan");
        }

        static Plan verified(Path session, String previous, String next) throws Exception {
            return new Plan(previous, next, UpdatePackages.verify(session, previous, KEY),
                    UpdatePackages.verify(session, next, KEY));
        }

        String encode() { return String.join("\n", previous, next, oldHash, newHash); }

        static Plan read(Path session) throws IOException {
            var lines = Files.readAllLines(session.resolve("plan"));
            if (lines.size() != 4) throw new IOException("Incomplete update plan");
            return new Plan(lines.get(0), lines.get(1), lines.get(2), lines.get(3));
        }
    }

    interface Machine {
        String version() throws Exception;
        void check(String expected) throws Exception;
        void change(String version, boolean remove) throws Exception;
    }

    enum Mode { APPLY, RECOVER, REVERT }
    enum Result { INSTALLED, RESTORED }

    static Result execute(Path pending, String sessionId, Plan plan, Machine machine, Mode mode)
            throws Exception {
        String record = sessionId + "\n" + plan.encode();
        if (mode == Mode.RECOVER) {
            if (!Files.readString(pending).equals(record)) throw new IOException("Journal mismatch");
        } else {
            if (Files.exists(pending)) throw new IOException("Unfinished update");
            machine.check(mode == Mode.REVERT ? plan.next : plan.previous);
            try (var journal = java.nio.channels.FileChannel.open(pending, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE)) {
                var bytes = java.nio.charset.StandardCharsets.UTF_8.encode(record);
                while (bytes.hasRemaining()) journal.write(bytes);
                journal.force(true);
            }
            if (mode == Mode.REVERT) return restore(pending, plan, machine);
            try {
                machine.change(plan.next, false);
                machine.check(plan.next);
            } catch (Exception failure) {
                try {
                    return restore(pending, plan, machine);
                } catch (Exception recovery) {
                    recovery.addSuppressed(failure);
                    throw recovery;
                }
            }
            Files.delete(pending);
            return Result.INSTALLED;
        }
        return restore(pending, plan, machine);
    }

    private static Result restore(Path pending, Plan plan, Machine machine) throws Exception {
        String version = machine.version();
        if (version != null && !version.equals(plan.next) && !version.equals(plan.previous))
            throw new IOException("Unexpected installation");
        if (WINDOWS && plan.next.equals(version)) machine.change(plan.next, true);
        machine.change(plan.previous, false);
        machine.check(plan.previous);
        Files.delete(pending);
        return Result.RESTORED;
    }

    static Path image() {
        return WINDOWS ? Path.of(System.getenv("LOCALAPPDATA"), NAME) : Path.of("/opt/openbullet-desktop");
    }

    static Path launcher(Path image) {
        return image.resolve(WINDOWS ? NAME + ".exe" : "bin/" + NAME);
    }

    static Path runningImage() {
        var path = Path.of(System.getProperty("jpackage.app-path")).getParent();
        return WINDOWS ? path : path.getParent();
    }

    static void copyImage(Path source, Path target) throws IOException {
        try (var tree = Files.walk(source)) {
            for (var item : (Iterable<Path>) tree::iterator) {
                if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
                var to = target.resolve(source.relativize(item));
                if (Files.isDirectory(item, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(to);
                else {
                    if (!Files.isRegularFile(item) || !item.toRealPath().startsWith(source.toRealPath()))
                        throw new IOException("Unexpected image entry");
                    Files.copy(item, to, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
    }

    static void cleanup(Path folder) throws IOException {
        try (var tree = Files.walk(folder)) {
            for (var item : tree.sorted(Comparator.reverseOrder()).toList()) Files.delete(item);
        }
    }

    static class NativeMachine implements Machine {
        final Path session;
        final Path image;
        final Plan plan;

        NativeMachine(Path session, Path image, Plan plan) {
            this.session = session;
            this.image = image;
            this.plan = plan;
        }

        @Override public String version() throws IOException {
            var config = image.resolve((WINDOWS ? "app/" : "lib/app/") + NAME + ".cfg");
            if (Files.notExists(config)) return null;
            String prefix = "java-options=-Djpackage.app-version=";
            return Files.readAllLines(config).stream().filter(line -> line.startsWith(prefix))
                    .map(line -> line.substring(prefix.length())).findFirst().orElseThrow(IOException::new);
        }

        @Override public void check(String expected) throws Exception {
            if (!expected.equals(version())) throw new IOException("Wrong application version");
            var scratch = Files.createTempDirectory(session, "check-");
            try {
                var process = new ProcessBuilder(launcher(image).toString(), "--verify-bundle", scratch.toString())
                        .directory(scratch.toFile()).start();
                if (!process.waitFor(90, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    throw new IOException("Application check timed out");
                }
                if (process.exitValue() != 0 || !Files.isSameFile(
                        image.resolve(WINDOWS ? "runtime" : "lib/runtime"),
                        Path.of(Files.readString(scratch.resolve("verified")))))
                    throw new IOException("Application check failed");
            } finally {
                cleanup(scratch);
            }
        }

        String elevation() { return "/usr/bin/pkexec"; }

        @Override public void change(String version, boolean remove) throws Exception {
            var file = session.resolve(version).resolve(UpdatePackages.name(version));
            if (!UpdatePackages.digest(file).equals(version.equals(plan.next) ? plan.newHash : plan.oldHash))
                throw new IOException("Changed installer");
            ProcessBuilder command = WINDOWS
                    ? new ProcessBuilder(Path.of(System.getenv("SystemRoot"), "System32", "msiexec.exe").toString(),
                        remove ? "/x" : "/i", file.toString(), "/qn", "/norestart")
                    : new ProcessBuilder(elevation(), "/usr/bin/dpkg", "--install", file.toString());
            if (command.redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start().waitFor() != 0)
                throw new IOException("Installer failed");
        }
    }
}
