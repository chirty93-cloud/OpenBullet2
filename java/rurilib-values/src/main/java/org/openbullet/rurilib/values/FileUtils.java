package org.openbullet.rurilib.values;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Local path, file name and text file utilities. */
public final class FileUtils {
    private static final String INVALID = File.separatorChar == '\\'
            ? "[\\x00-\\x1f<>:\"/\\\\|?*]" : "[\\x00/]";
    private static final Pattern INVALID_RUN = Pattern.compile(
            INVALID + "++(?:\\.++$)?|(?<!\\.)\\.++$", Pattern.UNIX_LINES);
    // UTF-32LE and UTF-16LE share the first two bytes of their byte order marks.
    private static final List<Charset> BOM_CHARSETS = List.of(StandardCharsets.UTF_32LE, StandardCharsets.UTF_32BE,
            StandardCharsets.UTF_16LE, StandardCharsets.UTF_16BE, StandardCharsets.UTF_8);

    private FileUtils() {}

    public static String replaceInvalidFileNameChars(String name) {
        return replaceInvalidFileNameChars(name, "_");
    }

    /** Replaces invalid runs and trailing dots. A null replacement removes them. */
    public static String replaceInvalidFileNameChars(String name, String replacement) {
        return INVALID_RUN.matcher(name).replaceAll(Matcher.quoteReplacement(Objects.toString(replacement, "")));
    }

    /**
     * Suggests a free name without reserving it. Use CREATE_NEW when writing.
     * Directories and dangling symbolic links also occupy a name.
     */
    public static Path getFirstAvailableFileName(Path file) throws IOException {
        String name = file.getFileName() == null ? "" : file.getFileName().toString();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            throw new IllegalArgumentException("Expected a file name");
        }
        int dot = name.lastIndexOf('.');
        String stem = dot < 0 ? name : name.substring(0, dot);
        String extension = dot < 0 || dot == name.length() - 1 ? "" : name.substring(dot);
        Path candidate = file;
        for (long suffix = 1; ; suffix++) {
            try {
                Files.readAttributes(candidate, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (NoSuchFileException available) {
                return candidate;
            }
            candidate = file.resolveSibling(stem + suffix + extension);
        }
    }

    /** Creates missing parent directories, leaving the file itself untouched. */
    public static void createPath(Path file) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
    }

    /**
     * Checks lexical containment and the real location of the nearest existing ancestor.
     * This is a point-in-time check. It cannot prevent concurrent filesystem changes.
     */
    public static void throwIfNotInCwd(Path path) throws IOException {
        Path cwd = Path.of("").toAbsolutePath().normalize();
        Path absolute = path.toAbsolutePath();
        Path normalized = absolute.normalize();
        if (!normalized.startsWith(cwd)) {
            throw new AccessDeniedException(path.toString());
        }
        Path realCwd = cwd.toRealPath();
        checkLocation(normalized, realCwd);
        // A symlink before ".." may change where the original path leads.
        if (!absolute.equals(normalized)) {
            checkLocation(absolute, realCwd);
        }
    }

    private static void checkLocation(Path path, Path realCwd) throws IOException {
        Path existing = path;
        while (existing.getParent() != null && Files.notExists(existing, LinkOption.NOFOLLOW_LINKS)) {
            existing = existing.getParent();
        }
        if (!existing.toRealPath().startsWith(realCwd)) {
            throw new AccessDeniedException(path.toString());
        }
    }

    /** Counts CR, LF and CRLF terminators, plus any final unterminated line. */
    public static long countLines(Path file) throws IOException {
        try (var input = new BufferedInputStream(Files.newInputStream(file));
             var reader = openText(input)) {
            char[] buffer = new char[8192];
            long lines = 0;
            boolean pendingText = false;
            boolean afterCr = false;
            int length;
            while ((length = reader.read(buffer)) != -1) {
                for (int i = 0; i < length; i++) {
                    char c = buffer[i];
                    if (c == '\r' || (c == '\n' && !afterCr)) {
                        lines++;
                    }
                    afterCr = c == '\r';
                    pendingText = !afterCr && c != '\n';
                }
            }
            return pendingText ? lines + 1 : lines;
        }
    }

    private static Reader openText(BufferedInputStream input) throws IOException {
        input.mark(4);
        byte[] prefix = input.readNBytes(4);
        input.reset();
        for (Charset charset : BOM_CHARSETS) {
            byte[] mark = "\ufeff".getBytes(charset);
            if (prefix.length >= mark.length && Arrays.equals(prefix, 0, mark.length, mark, 0, mark.length)) {
                input.skipNBytes(mark.length);
                return new InputStreamReader(input, charset);
            }
        }
        return new InputStreamReader(input, StandardCharsets.UTF_8);
    }
}
