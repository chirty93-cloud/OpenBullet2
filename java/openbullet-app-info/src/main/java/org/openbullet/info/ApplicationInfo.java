package org.openbullet.info;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

/** Bundled project metadata. Never read a license or URL from the user's working directory. */
public final class ApplicationInfo {
    private static final Pattern CREDIT = Pattern.compile("^- \\[([^]]+)]\\(.+\\)$", Pattern.MULTILINE);

    private ApplicationInfo() {}

    public static String buildVersion() { return resource("version.txt").strip(); }

    public static String license() { return resource("LICENSE"); }

    public static List<String> contributors() {
        return CREDIT.matcher(resource("CONTRIBUTORS.md")).results().map(match -> match.group(1)).toList();
    }

    private static String resource(String name) {
        try (var input = ApplicationInfo.class.getResourceAsStream(name)) {
            if (input == null) throw new IllegalStateException("Missing project resource: " + name);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
