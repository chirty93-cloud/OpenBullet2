package org.openbullet.info;

import java.io.IOException;
import org.openbullet.reporting.ReportDocument;
import java.nio.file.Path;
import java.util.List;

/** Snapshot of the releases visible when the user requested an export. */
public record ReleaseExport(String from, String to, List<ReleaseNotes.Release> entries) {
    public ReleaseExport {
        entries = List.copyOf(entries);
        if (entries.isEmpty()) throw new IllegalArgumentException("Empty comparison");
    }

    public ReportDocument document() {
        return new ReportDocument("OpenBullet  |  " + from + " → " + to, entries.stream()
                .map(entry -> new ReportDocument.Section(entry.title(),
                        entry.markdown().replaceFirst("^[^\\r\\n]*(?:\\R|$)", "")))
                .toList());
    }

    public void save(Path target) throws IOException {
        document().save(target);
    }
}
