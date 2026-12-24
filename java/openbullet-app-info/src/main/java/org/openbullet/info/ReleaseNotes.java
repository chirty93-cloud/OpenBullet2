package org.openbullet.info;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Bundled project releases in document order, independent of installed desktop updates. */
public final class ReleaseNotes {
    private static final Pattern HEADING = Pattern.compile(
            "^## ([0-9]+[.][0-9]+[.][0-9]+) [(]([0-9]{4}-[0-9]{2}-[0-9]{2})[)] *$", Pattern.MULTILINE);

    public record Release(String version, LocalDate date, String markdown) {
        public String title() { return version + " (" + date + ")"; }
    }

    private final String markdown;
    private final List<Release> releases;

    public static ReleaseNotes bundled() {
        return new ReleaseNotes(ApplicationInfo.resource("CHANGELOG.md"));
    }

    ReleaseNotes(String source) {
        markdown = source;
        var text = source.startsWith("\uFEFF") ? source.substring(1) : source;
        var headings = HEADING.matcher(text).results().toList();
        if (headings.isEmpty()) throw new IllegalStateException("Missing release headings");
        var entries = new ArrayList<Release>();
        var versions = new HashSet<String>();
        for (int i = 0; i < headings.size(); i++) {
            var heading = headings.get(i);
            String version = heading.group(1);
            if (!versions.add(version)) throw new IllegalStateException("Duplicate release");
            int end = i + 1 < headings.size() ? headings.get(i + 1).start() : text.length();
            entries.add(new Release(version, LocalDate.parse(heading.group(2)),
                    text.substring(heading.start(), end).stripTrailing()));
        }
        releases = List.copyOf(entries);
    }

    public String markdown() { return markdown; }
    public List<Release> releases() { return releases; }

    public List<Release> search(String query) {
        String needle = query.strip().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) return releases;
        return releases.stream().filter(entry ->
                entry.markdown().toLowerCase(Locale.ROOT).contains(needle)).toList();
    }
}
