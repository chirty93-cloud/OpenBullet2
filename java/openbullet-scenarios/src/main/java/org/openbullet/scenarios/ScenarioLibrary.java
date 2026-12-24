package org.openbullet.scenarios;

import org.openbullet.simulation.ControlScenario;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** A flat, user-owned collection. Names are labels, never paths. */
public final class ScenarioLibrary {
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} _-]{0,63}");
    private final Path directory;

    public ScenarioLibrary(Path directory) { this.directory = directory; }

    public static boolean validName(String name) {
        return NAME.matcher(name).matches() && !name.endsWith(" ")
                && !name.matches("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]");
    }

    private Path file(String name) throws IOException {
        if (!validName(name)) throw new IllegalArgumentException("Invalid scenario name");
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw new IOException("Invalid scenario directory");
        return directory.resolve(name + ".json");
    }

    public List<String> names() throws IOException {
        if (Files.notExists(directory, NOFOLLOW_LINKS)) return List.of();
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw new IOException("Invalid scenario directory");
        try (var files = Files.list(directory)) {
            return files.filter(path -> Files.isRegularFile(path, NOFOLLOW_LINKS))
                    .map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".json"))
                    .map(name -> name.substring(0, name.length() - 5)).filter(ScenarioLibrary::validName)
                    .sorted().toList();
        }
    }

    public ScenarioJson.Document load(String name) throws IOException {
        return ScenarioStore.read(file(name));
    }

    public void add(String name, ControlScenario scenario) throws IOException {
        if (!validName(name)) throw new IllegalArgumentException("Invalid scenario name");
        Files.createDirectories(directory);
        ScenarioStore.saveAs(file(name), scenario);
    }
}
