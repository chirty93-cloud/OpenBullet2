package org.openbullet.settings;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Resolves trusted host configuration without creating directories or opening SQLite. */
public final class UserDataDirectoryProvider {
    private static final Pattern DATA_SOURCE = Pattern.compile(
            "(?i)\\s*Data Source\\s*=\\s*+([^;\"'|\\p{Cntrl}]++);?\\s*");

    private final Path workingDirectory;
    private final Path rootPath;

    public UserDataDirectoryProvider(Path workingDirectory, UserDataSettingsOptions options) {
        this.workingDirectory = workingDirectory.toAbsolutePath();
        rootPath = this.workingDirectory.resolve(options.userDataFolder());
    }

    public Path rootPath() {
        return rootPath;
    }

    /** Like Path.Combine, an absolute segment replaces the preceding path. */
    public Path getPath(String... segments) {
        Path path = rootPath;
        for (String segment : segments) path = path.resolve(segment);
        return path;
    }

    public Path nativeDatabase() {
        return getPath("OpenBullet.db");
    }

    /** Accept only the repository's single, unquoted Data Source setting. Never guess a fallback. */
    public Path webDatabase(String defaultConnection) {
        var match = DATA_SOURCE.matcher(defaultConnection == null ? "" : defaultConnection);
        if (match.matches()) {
            String file = match.group(1).strip();
            if (!file.isEmpty() && !file.equalsIgnoreCase(":memory:")
                    && !file.regionMatches(true, 0, "file:", 0, 5)) {
                try {
                    return workingDirectory.resolve(file);
                } catch (InvalidPathException ignored) {
                    // The exception includes configuration text. Do not retain it as a cause.
                }
            }
        }
        throw new IllegalArgumentException("Expected a single SQLite file in DefaultConnection");
    }
}
