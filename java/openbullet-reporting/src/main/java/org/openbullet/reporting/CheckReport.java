package org.openbullet.reporting;

import java.util.ArrayList;
import java.util.List;

/** Only named checks, their public status and aggregate counters belong in an export. */
public final class CheckReport {
    public record Counts(int tablesChecked, long invalidIds, long foreignKeyViolations) {
        public Counts {
            if (tablesChecked < 0 || invalidIds < 0 || foreignKeyViolations < 0)
                throw new IllegalArgumentException("Negative count");
        }
    }

    private final String title;
    private final List<ReportDocument.Section> sections = new ArrayList<>();

    private final String tables, ids, keys;

    public CheckReport(String title) {
        this(title, "Tables checked", "Invalid IDs", "Foreign key violations");
    }

    public CheckReport(String title, String tables, String ids, String keys) {
        this.title = title;
        this.tables = tables;
        this.ids = ids;
        this.keys = keys;
    }

    public CheckReport add(String name, String status, Counts counts) {
        String body = status;
        if (counts != null) {
            body += "\n- " + tables + ": " + counts.tablesChecked()
                    + "\n- " + ids + ": " + counts.invalidIds()
                    + "\n- " + keys + ": " + counts.foreignKeyViolations();
        }
        sections.add(new ReportDocument.Section(name, body));
        return this;
    }

    public ReportDocument document() { return new ReportDocument(title, sections); }
}
