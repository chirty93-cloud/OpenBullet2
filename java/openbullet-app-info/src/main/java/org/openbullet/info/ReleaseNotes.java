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

    /** Newest first, excluding the starting version and including the destination. */
    public List<Release> between(String from, String to) {
        int start = indexOf(from);
        int end = indexOf(to);
        if (start < end) throw new IllegalArgumentException("Starting release is newer than destination");
        return releases.subList(end, start);
    }

    private int indexOf(String version) {
        for (int i = 0; i < releases.size(); i++) {
            if (releases.get(i).version().equals(version)) return i;
        }
        throw new java.util.NoSuchElementException("Unknown release");
    }

    public static String markdown(List<Release> entries) {
        return entries.stream().map(Release::markdown).collect(java.util.stream.Collectors.joining("\n\n"));
    }

    public List<Release> search(String query) {
        return search(releases, query);
    }

    public static List<Release> search(List<Release> entries, String query) {
        String needle = query.strip().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) return List.copyOf(entries);
        return entries.stream().filter(entry ->
                entry.markdown().toLowerCase(Locale.ROOT).contains(needle)).toList();
    }
}
