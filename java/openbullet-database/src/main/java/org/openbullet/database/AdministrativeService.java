package org.openbullet.database;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Local, read-only view of a Core database against an independently trusted schema. */
public final class AdministrativeService {
    private final SqliteDatabase database;
    private final DatabaseSchema expected;

    public AdministrativeService(SqliteDatabase database, DatabaseSchema expected) {
        this.database = Objects.requireNonNull(database);
        this.expected = Objects.requireNonNull(expected);
    }

    /** A failed key check returns diagnostics only. A schema or decoding error aborts the read. */
    public Snapshot load() throws SQLException {
        return database.readSnapshot(db -> {
            var report = CoreIntegrityRepository.inspect(db, expected);
            return new Snapshot(report, report.valid() ? GuestSummaryRepository.getAll(db) : List.of());
        });
    }

    public record Snapshot(CoreIntegrityRepository.Report integrity, List<GuestEntity.Summary> guests) {
        public Snapshot {
            guests = List.copyOf(guests);
            if (!integrity.valid() && !guests.isEmpty()) {
                throw new IllegalArgumentException("Invalid integrity report with guest data");
            }
        }

        public Optional<GuestEntity.Summary> guest(int id) {
            return guests.stream().filter(guest -> guest.id() == id).findFirst();
        }

        @Override public String toString() {
            return "Snapshot[integrity=" + integrity + ", guestCount=" + guests.size() + "]";
        }
    }
}
