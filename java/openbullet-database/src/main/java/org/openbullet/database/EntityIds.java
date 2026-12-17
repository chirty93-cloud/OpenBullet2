package org.openbullet.database;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLDataException;
import java.sql.SQLException;
import java.sql.Types;

/** Exact SQLite INTEGER to Core Int32 conversion. JDBC column and parameter indices start at one. */
public final class EntityIds {
    private EntityIds() {}

    /** Read a non-null Entity.Id, including keys returned by INSERT ... RETURNING. */
    public static int read(ResultSet row, int column) throws SQLException {
        Integer id = readNullable(row, column);
        if (id == null) throw new SQLDataException("Expected a non-null entity ID", "22004");
        return id;
    }

    /** For optional references or outer joins only. Preserve SQL NULL separately from zero. */
    public static Integer readNullable(ResultSet row, int column) throws SQLException {
        // Xerial getInt/getLong coerce text and real values and may silently truncate keys.
        Object value = row.getObject(column);
        return switch (value) {
            case null -> null;
            case Integer id -> id;
            case Long id -> {
                if (id < Integer.MIN_VALUE || id > Integer.MAX_VALUE) {
                    throw new SQLDataException("Entity ID outside Int32 range", "22003");
                }
                yield id.intValue();
            }
            default -> throw new SQLDataException("Expected an SQLite INTEGER entity ID", "22005");
        };
    }

    /** Bind an explicit key. For database-generated keys omit the ID column on insert. */
    public static void bind(PreparedStatement statement, int parameter, int id) throws SQLException {
        statement.setInt(parameter, id);
    }

    public static void bindNullable(PreparedStatement statement, int parameter, Integer id) throws SQLException {
        if (id == null) statement.setNull(parameter, Types.INTEGER);
        else bind(statement, parameter, id);
    }
}
