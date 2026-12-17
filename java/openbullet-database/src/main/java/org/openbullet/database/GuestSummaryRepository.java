package org.openbullet.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Read-only administrative projection. Never retrieves private account fields. */
public final class GuestSummaryRepository {
    private static final String SELECT = "SELECT Id, Username, AccessExpiration FROM main.Guests";
    private final SqliteDatabase database;

    public GuestSummaryRepository(SqliteDatabase database) {
        this.database = Objects.requireNonNull(database);
    }

    private static GuestEntity.Summary read(ResultSet row) throws SQLException {
        return new GuestEntity.Summary(EntityIds.read(row, 1), SqliteValues.readNullableText(row, 2),
                SqliteValues.readDateTime(row, 3));
    }

    public Optional<GuestEntity.Summary> get(int id) throws SQLException {
        return database.read(db -> {
            try (var sql = db.prepareStatement(SELECT + " WHERE Id=?")) {
                EntityIds.bind(sql, 1, id);
                try (var rows = sql.executeQuery()) {
                    return rows.next() ? Optional.of(read(rows)) : Optional.empty();
                }
            }
        });
    }

    public List<GuestEntity.Summary> getAll() throws SQLException {
        return database.read(GuestSummaryRepository::getAll);
    }

    static List<GuestEntity.Summary> getAll(Connection db) throws SQLException {
        var result = new ArrayList<GuestEntity.Summary>();
        try (var sql = db.createStatement(); var rows = sql.executeQuery(SELECT + " ORDER BY Id")) {
            while (rows.next()) result.add(read(rows));
        }
        return List.copyOf(result);
    }
}
