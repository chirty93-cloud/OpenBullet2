package org.openbullet.settings;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.WRITE;

/** Local CSS files in a private, trusted Themes directory. CSS is never interpreted here. */
public final class ThemeStore {
    private static final Pattern DEVICE = Pattern.compile(
            "(?i)(con|prn|aux|nul|com[1-9¹²³]|lpt[1-9¹²³]) *(\\..*)?");
    private final Path directory;

    /** Open an existing directory. A missing migration source must not look like an empty one. */
    public ThemeStore(Path directory) throws IOException {
        this.directory = directory.toAbsolutePath();
        checkDirectory();
    }

    private void checkDirectory() throws IOException {
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw new IOException("Expected a theme directory");
    }

    static String validate(String name) {
        if (name.isBlank() || name.endsWith(".") || name.endsWith(" ") || name.contains(".css")
                || DEVICE.matcher(name).matches()
                || name.chars().anyMatch(c -> Character.isISOControl(c) || "<>:\"/\\|?*".indexOf(c) >= 0)) {
            throw new IllegalArgumentException("Expected a portable theme name without extension");
        }
        return name;
    }

    Path file(String name) {
        return directory.resolve(validate(name) + ".css");
    }

    /** Sorted, top-level names without the lowercase .css suffix. */
    public List<String> names() throws IOException {
        checkDirectory();
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        try (var files = Files.newDirectoryStream(directory)) {
            for (var path : files) {
                String filename = path.getFileName().toString();
                if (!filename.endsWith(".css") || Files.isDirectory(path, NOFOLLOW_LINKS)) continue;
                if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) throw new IOException("Expected a regular CSS file");
                String name = validate(filename.substring(0, filename.length() - 4));
                if (!names.add(name)) throw new IOException("Ambiguous theme names");
            }
        }
        return List.copyOf(names);
    }

    public enum Selection { PRESENT, MISSING, CASE_MISMATCH, UNSET }

    /** Check portability without loading CSS or relying on filesystem case sensitivity. */
    public Selection selection(String name) throws IOException {
        if (name.isBlank()) return Selection.UNSET;
        validate(name);
        for (String candidate : names()) {
            if (candidate.equals(name)) return Selection.PRESENT;
            if (candidate.equalsIgnoreCase(name)) return Selection.CASE_MISMATCH;
        }
        return Selection.MISSING;
    }

    /** The administrative ThemeDto list contains names only. */
    public String webJson() throws IOException {
        var result = new JsonArray();
        for (String name : names()) {
            var item = new JsonObject();
            item.addProperty("name", name);
            result.add(item);
        }
        return result.toString();
    }

    public byte[] read(String name) throws IOException {
        checkDirectory();
        var path = file(name);
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) throw new IOException("Expected a regular CSS file");
        try (var input = Files.newInputStream(path, NOFOLLOW_LINKS)) {
            return input.readAllBytes();
        }
    }

    /** Match the Web fallback for a missing stylesheet. Invalid names and I/O errors remain visible. */
    public byte[] selected(CustomizationSettings settings) throws IOException {
        checkDirectory();
        String name = settings.theme();
        if (name.isBlank() || Files.notExists(file(name), NOFOLLOW_LINKS)) return new byte[0];
        return read(name);
    }

    /** Import without replacing a theme, including a case variant. */
    public void saveNew(String name, byte[] css) throws IOException {
        synchronized (SettingsFiles.LOCK) {
            var target = file(name);
            if (selection(name) != Selection.MISSING) throw new java.nio.file.FileAlreadyExistsException(name);
            try (var next = new SettingsFiles.PendingFile(target, java.nio.ByteBuffer.wrap(css))) {
                next.publishNew();
            }
        }
    }

    /** Replace a local theme atomically using its name without the extension. */
    public void save(String name, byte[] css) throws IOException {
        synchronized (SettingsFiles.LOCK) {
            var target = file(name);
            for (String existing : names()) {
                if (!existing.equals(name) && existing.equalsIgnoreCase(name)) {
                    throw new IOException("Ambiguous theme names");
                }
            }
            SettingsFiles.replace(target, css);
        }
    }

    /** Offline transfer to a new directory. Never replace an existing destination. */
    public ThemeStore copyTo(Path destination) throws IOException {
        synchronized (SettingsFiles.LOCK) {
            return create(destination, names(), (name, target) -> {
                try (var input = Files.newInputStream(file(name), NOFOLLOW_LINKS);
                     var output = Files.newOutputStream(target, WRITE, NOFOLLOW_LINKS)) {
                    input.transferTo(output);
                }
                if (Files.mismatch(file(name), target) != -1) throw new IOException("Theme copy mismatch");
            });
        }
    }

    @FunctionalInterface
    interface Writer {
        void write(String name, Path target) throws IOException;
    }

    static ThemeStore create(Path destination, Iterable<String> names, Writer writer) throws IOException {
        var created = new ArrayList<Path>();
        Files.createDirectory(destination);
        try {
            var copy = new ThemeStore(destination);
            for (String name : names) {
                var target = Files.createFile(copy.file(name));
                created.add(target);
                writer.write(name, target);
            }
            return copy;
        } catch (IOException | RuntimeException error) {
            created.add(destination);
            for (var path : created) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException cleanup) {
                    error.addSuppressed(cleanup);
                }
            }
            throw error;
        }
    }
}
