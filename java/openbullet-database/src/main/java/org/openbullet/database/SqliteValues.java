package org.openbullet.database;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLDataException;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.Locale;

/** Microsoft.Data.Sqlite scalar formats with strict Xerial JDBC storage-class checks. */
public final class SqliteValues {
    private static final DateTimeFormatter DATE_TIME = new DateTimeFormatterBuilder()
            .appendValue(ChronoField.YEAR, 4)
            .appendPattern("-MM-dd HH:mm:ss")
            .appendFraction(ChronoField.NANO_OF_SECOND, 0, 7, true)
            .toFormatter(Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    private SqliteValues() {}

    private static <T> T required(T value) throws SQLDataException {
        if (value == null) throw new SQLDataException("Unexpected SQL NULL", "22004");
        return value;
    }

    public static String readNullableText(ResultSet row, int column) throws SQLException {
        return switch (row.getObject(column)) {
            case null -> null;
            case String text -> text;
            default -> throw new SQLDataException("Expected SQLite TEXT", "22005");
        };
    }

    public static String readText(ResultSet row, int column) throws SQLException {
        return required(readNullableText(row, column));
    }

    public static void bindText(PreparedStatement sql, int index, String value) throws SQLException {
        sql.setString(index, required(value));
    }

    public static void bindNullableText(PreparedStatement sql, int index, String value) throws SQLException {
        if (value == null) sql.setNull(index, Types.VARCHAR);
        else bindText(sql, index, value);
    }

    public static Boolean readNullableBoolean(ResultSet row, int column) throws SQLException {
        Object value = row.getObject(column);
        if (value == null) return null;
        if (!(value instanceof Integer || value instanceof Long)) {
            throw new SQLDataException("Expected SQLite INTEGER for boolean", "22005");
        }
        long number = ((Number) value).longValue();
        if (number == 0) return false;
        if (number == 1) return true;
        throw new SQLDataException("Expected boolean code 0 or 1", "22003");
    }

    public static boolean readBoolean(ResultSet row, int column) throws SQLException {
        return required(readNullableBoolean(row, column));
    }

    public static void bindBoolean(PreparedStatement sql, int index, boolean value) throws SQLException {
        sql.setInt(index, value ? 1 : 0);
    }

    public static void bindNullableBoolean(PreparedStatement sql, int index, Boolean value) throws SQLException {
        if (value == null) sql.setNull(index, Types.INTEGER);
        else bindBoolean(sql, index, value);
    }

    /** DateTime.Kind is absent from SQLite. Preserve wall time independently of JVM settings. */
    public static LocalDateTime readNullableDateTime(ResultSet row, int column) throws SQLException {
        String text = readNullableText(row, column);
        if (text == null) return null;
        try {
            var value = LocalDateTime.parse(text, DATE_TIME);
            if (value.getYear() > 0 && !text.endsWith(".")) return value;
        } catch (DateTimeParseException ignored) {
            // Do not include the column contents in diagnostics.
        }
        throw new SQLDataException("Invalid SQLite DateTime text", "22007");
    }

    public static LocalDateTime readDateTime(ResultSet row, int column) throws SQLException {
        return required(readNullableDateTime(row, column));
    }

    public static void bindDateTime(PreparedStatement sql, int index, LocalDateTime value) throws SQLException {
        required(value);
        if (value.getYear() < 1 || value.getYear() > 9999 || value.getNano() % 100 != 0) {
            throw new SQLDataException("Value cannot be represented exactly as System.DateTime", "22008");
        }
        sql.setString(index, DATE_TIME.format(value));
    }

    public static void bindNullableDateTime(PreparedStatement sql, int index, LocalDateTime value) throws SQLException {
        if (value == null) sql.setNull(index, Types.VARCHAR);
        else bindDateTime(sql, index, value);
    }
}
