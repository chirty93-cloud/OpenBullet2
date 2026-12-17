package org.openbullet.database;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * An ordered set of trusted, application-supplied SQLite migrations.
 * Only the private snapshot is changed. The source and existing destinations are never replaced.
 */
public final class DatabaseMigration {
    /** One SQL statement per entry. Use transaction-safe SQL from the release, never user input. */
    public record Step(DatabaseSchema before, DatabaseSchema after, List<String> statements) {
        public Step {
            Objects.requireNonNull(before);
            Objects.requireNonNull(after);
            statements = List.copyOf(statements);
            if (statements.isEmpty() || statements.stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("Expected nonempty migration statements");
            }
            if (before.applicationId() != after.applicationId() || after.userVersion() < before.userVersion()) {
                throw new IllegalArgumentException("Cannot change application ID or decrease user_version");
            }
            if (after.migrations().size() < before.migrations().size()
                    || !after.migrations().subList(0, before.migrations().size()).equals(before.migrations())) {
                throw new IllegalArgumentException("Migration history must extend the previous history");
            }
        }
    }

    // EF Core migration IDs registered by the five .Designer.cs files at revision 6b244ac7.
    private static final List<String> CORE_HISTORY = List.of(
            "20201228145119_Initial",
            "20240220175839_ProxyGroupDeleteRelationships",
            "20260517130000_AddProxyQuality",
            "20260525061437_AddJobLastRunOutcome",
            "20260525135155_ChangeWordlistTotalToLong");

    private final List<Step> steps;
    private final DatabaseSchema target;

    /** Carry the current Core schema forward without inventing EF migrations for JSON models. */
    public static DatabaseMigration forCurrentCore(DatabaseSchema trustedReference) {
        if (!trustedReference.migrations().equals(CORE_HISTORY)) {
            throw new IllegalArgumentException("Expected the complete Core migration history at 6b244ac7");
        }
        return new DatabaseMigration(trustedReference);
    }

    private DatabaseMigration(DatabaseSchema trustedReference) {
        steps = List.of();
        target = trustedReference;
    }

    public DatabaseMigration(List<Step> steps) {
        this.steps = List.copyOf(steps);
        if (this.steps.isEmpty()) throw new IllegalArgumentException("Empty migration plan");
        var expected = this.steps.getFirst().before();
        var seen = new HashSet<DatabaseSchema>();
        seen.add(expected);
        for (Step step : this.steps) {
            if (!step.before().equals(expected) || !seen.add(step.after())) {
                throw new IllegalArgumentException("Expected a continuous plan with distinct schema versions");
            }
            expected = step.after();
        }
        target = expected;
    }

    /** Publishes a new plain SQLite database and returns its SHA-256. Already applied steps are skipped. */
    public String migrate(Path source, Path destination) throws IOException, SQLException {
        return DatabaseBackup.publishSnapshot(source, destination, this);
    }

    void applyTo(Path snapshot) throws SQLException {
        String url = "jdbc:sqlite:" + snapshot.toUri().toASCIIString() + "?mode=rw";
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
            sql.execute("PRAGMA trusted_schema=OFF");
            sql.execute("PRAGMA foreign_keys=ON");
            db.setAutoCommit(false);
            try {
                var current = DatabaseSchema.read(sql);
                int start = 0;
                while (start < steps.size() && !steps.get(start).before().equals(current)) start++;
                if (start == steps.size()) target.requireMatch(current);
                for (int i = start; i < steps.size(); i++) {
                    var step = steps.get(i);
                    for (String statement : step.statements()) sql.execute(statement);
                    sql.execute("PRAGMA user_version=" + step.after().userVersion());
                    step.after().requireMatch(DatabaseSchema.read(sql));
                }
                db.commit();
            } catch (SQLException | RuntimeException error) {
                try {
                    db.rollback();
                } catch (SQLException rollbackError) {
                    error.addSuppressed(rollbackError);
                }
                throw error;
            }
        }
    }
}
