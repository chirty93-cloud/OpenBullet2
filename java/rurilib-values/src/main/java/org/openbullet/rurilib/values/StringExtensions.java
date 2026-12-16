package org.openbullet.rurilib.values;

import java.nio.file.Path;
import java.util.regex.Pattern;

/** String operations indexed by UTF-16 code unit, as in System.String. */
public final class StringExtensions {
    private static final Pattern INNER_CAPITALS = Pattern.compile("\\B[A-Z]+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern EDGE_WHITESPACE = Pattern.compile(
            "\\A\\s++|(?<!\\s)\\s++\\z", Pattern.UNICODE_CHARACTER_CLASS);

    private StringExtensions() {}

    /**
     * Lexical comparison on the current platform, including the base itself.
     * Accepts both separator styles. Does not inspect symbolic links.
     */
    public static boolean isSubPathOf(String path, String baseDirectory) {
        Path base = Path.of(baseDirectory.replace('\\', '/')).toAbsolutePath().normalize();
        return base.resolve(path.replace('\\', '/')).toAbsolutePath().normalize().startsWith(base);
    }

    public static String toValidFileName(String fileName) {
        return toValidFileName(fileName, true);
    }

    /** Applies the source's file name cleanup and then trims Unicode whitespace. */
    public static String toValidFileName(String fileName, boolean underscore) {
        String cleaned = FileUtils.replaceInvalidFileNameChars(fileName, underscore ? "_" : "");
        return EDGE_WHITESPACE.matcher(cleaned).replaceAll("");
    }

    public static String padLeftToNearestMultiple(String text, int factor) {
        return padLeftToNearestMultiple(text, factor, '0');
    }

    public static String padLeftToNearestMultiple(String text, int factor, char padding) {
        if (factor <= 0) {
            throw new IllegalArgumentException("factor must be positive");
        }
        int count = Math.floorMod(-text.length(), factor);
        return count == 0 ? text : String.valueOf(padding).repeat(count) + text;
    }

    public static String[] splitInChunks(String text, int size) {
        return splitInChunks(text, size, true);
    }

    public static String[] splitInChunks(String text, int size, boolean allowShortLastChunk) {
        if (size <= 0) {
            throw new IllegalArgumentException("size must be positive");
        }
        if (!allowShortLastChunk && text.length() % size != 0) {
            throw new IllegalArgumentException("Incomplete final chunk");
        }
        String[] result = new String[Math.ceilDiv(text.length(), size)];
        for (int i = 0; i < result.length; i++) {
            int start = i * size;
            result[i] = text.substring(start, start + Math.min(size, text.length() - start));
        }
        return result;
    }

    public static String rightMostCharacters(String text, int length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must be non-negative");
        }
        return text.substring(Math.max(0, text.length() - length));
    }

    /** Appends only the part of the ending that does not overlap the text's suffix. */
    public static String withEnding(String text, String ending) {
        if (text == null) {
            return ending;
        }
        int first = Math.max(0, text.length() - ending.length());
        for (int start = first; start < text.length(); start++) {
            // A suffix cannot begin halfway through a supplementary character.
            if (start > 0 && Character.isSurrogatePair(text.charAt(start - 1), text.charAt(start))) {
                continue;
            }
            int overlap = text.length() - start;
            if (text.regionMatches(start, ending, 0, overlap)) {
                return text + ending.substring(overlap);
            }
        }
        return text + ending;
    }

    public static String truncatePretty(String text, int maxLength) {
        if (maxLength < 0) {
            throw new IllegalArgumentException("maxLength must be non-negative");
        }
        return text.length() <= maxLength ? text : text.substring(0, maxLength) + " [...]";
    }

    /** Counts non-overlapping, case-sensitive matches. */
    public static int countOccurrences(String text, String search) {
        if (search.isEmpty()) {
            throw new IllegalArgumentException("search must not be empty");
        }
        int count = 0;
        int offset = 0;
        while ((offset = text.indexOf(search, offset)) >= 0) {
            count++;
            offset += search.length();
        }
        return count;
    }

    /** Counts LF and CRLF, including the empty line after a final newline. */
    public static int countLines(String text) {
        return 1 + countOccurrences(text, "\n");
    }

    public static String unescape(String text) {
        return unescape(text, false);
    }

    public static String unescape(String text, boolean useSystemNewLine) {
        return text.replaceAll("(?<!\\\\)\\\\r\\\\n", useSystemNewLine ? System.lineSeparator() : "\r\n")
                .replaceAll("(?<!\\\\)\\\\n", useSystemNewLine ? System.lineSeparator() : "\n")
                .replaceAll("(?<!\\\\)\\\\t", "\t")
                .replace("\\\\r\\\\n", "\\r\\n")
                .replace("\\\\n", "\\n")
                .replace("\\\\t", "\\t");
    }

    public static String toReadableName(String name) {
        if (name.isEmpty()) {
            return name;
        }
        String spaced = INNER_CAPITALS.matcher(name).replaceAll(match -> {
            String capitals = match.group();
            if (match.end() == name.length()) {
                return capitals;
            }
            // In "myHTTPServer" the final capital starts the next word.
            int last = capitals.length() - 1;
            return last == 0 ? " " + capitals : " " + capitals.substring(0, last) + " " + capitals.charAt(last);
        });
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    /** Title-cases the first letter of each alphanumeric group for en-US and pl-PL. */
    public static String beautifyName(String name) {
        var result = new StringBuilder(name.length());
        boolean firstLetter = true;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isLetter(c)) {
                char lower = Character.toLowerCase(c);
                result.append(firstLetter ? Character.toTitleCase(lower) : lower);
                firstLetter = false;
            } else if (Character.isDigit(c)) {
                result.append(c);
            } else {
                result.append(' ');
                firstLetter = true;
            }
        }
        return result.toString();
    }
}
