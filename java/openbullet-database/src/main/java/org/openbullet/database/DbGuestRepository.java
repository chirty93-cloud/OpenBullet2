package org.openbullet.database;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/** Maps only the scalar columns of the Core Guests table. */
public final class DbGuestRepository extends DbRepository<GuestEntity> implements IGuestRepository {
    public DbGuestRepository(SqliteDatabase database) {
        super(database, "Guests", List.of("Username", "AccessExpiration"),
                List.of("PasswordHash", "AllowedAddresses"));
    }

    @Override protected GuestEntity readFields(ResultSet row) throws SQLException {
        var guest = new GuestEntity();
        guest.setUsername(SqliteValues.readNullableText(row, 1));
        guest.setAccessExpiration(SqliteValues.readDateTime(row, 2));
        guest.setPasswordHash(SqliteValues.readNullableText(row, 3));
        guest.setAllowedAddresses(SqliteValues.readNullableText(row, 4));
        return guest;
    }

    @Override protected void bindFields(PreparedStatement sql, GuestEntity guest) throws SQLException {
        SqliteValues.bindNullableText(sql, 1, guest.getUsername());
        SqliteValues.bindDateTime(sql, 2, guest.getAccessExpiration());
    }
}
