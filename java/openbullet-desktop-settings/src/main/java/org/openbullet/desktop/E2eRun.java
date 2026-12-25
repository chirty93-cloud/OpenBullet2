package org.openbullet.desktop;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** The trusted development checkout is configured outside the profile and log files. */
final class E2eRun {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss-SSS", Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    private final Path suite;
    private Process child;
    private boolean cancelled;

    E2eRun(Path suite) { this.suite = suite; }

    static Path configuredSuite() {
        var path = System.getenv("OPENBULLET_CORE_E2E");
        if (path == null || !System.getProperty("os.name").equals("Linux")) return null;
        try {
            var suite = Path.of(path);
            if (suite.isAbsolute() && Files.isRegularFile(suite.resolve("run.py"), NOFOLLOW_LINKS)
                    && Files.isRegularFile(suite.resolve("worker.py"), NOFOLLOW_LINKS)
                    && Files.isExecutable(Path.of("/usr/bin/python3"))) return suite;
        } catch (IllegalArgumentException ignored) { }
        return null;
    }

    static List<Path> history(Path root) throws IOException {
        if (Files.notExists(root, NOFOLLOW_LINKS)) return List.of();
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) throw new IOException();
        try (var dirs = Files.list(root)) {
            return dirs.filter(p -> p.getFileName().toString().matches("[0-9]{8}-[0-9]{6}-[0-9]{3}-[0-9]+"))
                    .filter(p -> Files.isDirectory(p, NOFOLLOW_LINKS))
                    .filter(p -> Files.isRegularFile(p.resolve("events.jsonl"), NOFOLLOW_LINKS))
                    .sorted(java.util.Comparator.reverseOrder()).toList();
        }
    }

    synchronized void cancel() {
        cancelled = true;
        if (child != null && child.isAlive()) {
            var handle = child.toHandle();
            handle.destroy();
            Thread.startVirtualThread(() -> {
                try {
                    if (!child.waitFor(5, TimeUnit.SECONDS)) handle.destroyForcibly();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
        }
    }

    private synchronized Process launch() throws IOException {
        if (cancelled) return null;
        var builder = new ProcessBuilder("/usr/bin/python3", "-I", suite.resolve("run.py").toString())
                .directory(suite.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().keySet().retainAll(List.of("PATH", "JAVA_HOME", "DOTNET_ROOT", "LANG"));
        return child = builder.start();
    }

    Path execute(Path root, Consumer<String> consume) throws IOException, InterruptedException {
        Files.createDirectories(root);
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) throw new IOException();
        Path directory = Files.createTempDirectory(root, DATE.format(Instant.now()) + "-");
        try (var log = Files.newBufferedWriter(directory.resolve("events.jsonl"), StandardCharsets.UTF_8, CREATE_NEW)) {
            String complete = null;
            int code = -1;
            try {
                var process = launch();
                if (process != null) {
                    process.getOutputStream().close();
                    try (var input = process.inputReader(StandardCharsets.UTF_8)) {
                        int n = 0;
                        String line;
                        while ((line = input.readLine()) != null) {
                            if (++n > 999 || line.length() > 2048 || complete != null) throw new IOException();
                            var event = com.google.gson.JsonParser.parseString(line).getAsJsonObject();
                            if (event.get("side").getAsString().equals("observer") &&
                                    List.of("complete", "failed", "cancelled").contains(event.get("phase").getAsString())) {
                                complete = line;
                                continue;
                            }
                            consume.accept(line);
                            log.write(line + "\n");
                            log.flush();
                        }
                    }
                    code = process.waitFor();
                }
            } catch (IOException | RuntimeException error) {
                complete = null;
            } finally {
                if (child != null && child.isAlive()) {
                    child.destroyForcibly();
                    child.waitFor();
                }
            }
            String last;
            synchronized (this) {
                if (cancelled) last = "{\"side\":\"observer\",\"phase\":\"cancelled\"}";
                else if (code == 0 && complete != null) last = complete;
                else last = "{\"side\":\"observer\",\"phase\":\"failed\"}";
            }
            consume.accept(last);
            log.write(last + "\n");
        }
        return directory;
    }
}
