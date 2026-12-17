package org.openbullet.database;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLDataException;
import java.sql.SQLException;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class SqliteValuesTest {
    private Connection db;

    @BeforeEach void open() throws SQLException {
        db = DriverManager.getConnection("jdbc:sqlite::memory:");
    }

    @AfterEach void close() throws SQLException {
        db.close();
    }

    // Microsoft.Data.Sqlite 10.0.7 output, including MinValue, MaxValue and one tick.
    @ParameterizedTest
    @CsvSource({"0001-01-01 00:00:00, 0001-01-01T00:00:00",
            "9999-12-31 23:59:59.9999999, 9999-12-31T23:59:59.9999999",
            "2024-02-29 12:34:56.0000001, 2024-02-29T12:34:56.0000001",
            "2025-03-30 02:30:00.12, 2025-03-30T02:30:00.120"})
    void matchesDotNetTextInBothDirections(String text, String iso) throws SQLException {
        var time = LocalDateTime.parse(iso);
        try (var sql = db.prepareStatement("SELECT ?, ?, ?")) {
            sql.setString(1, text);
            SqliteValues.bindDateTime(sql, 2, time);
            SqliteValues.bindNullableDateTime(sql, 3, time);
            try (var row = sql.executeQuery()) {
                assertTrue(row.next());
                assertEquals(time, SqliteValues.readDateTime(row, 1));
                assertEquals(text, row.getObject(2));
                assertEquals(time, SqliteValues.readNullableDateTime(row, 3));
            }
        }
    }

    @Test void distinguishesNullFalseAndEmptyText() throws SQLException {
        try (var sql = db.prepareStatement("SELECT ?, ?, ?, ?, ?, ?, ?")) {
            SqliteValues.bindNullableDateTime(sql, 1, null);
            SqliteValues.bindNullableBoolean(sql, 2, null);
            SqliteValues.bindNullableText(sql, 3, null);
            SqliteValues.bindBoolean(sql, 4, false);
            SqliteValues.bindNullableBoolean(sql, 5, true);
            SqliteValues.bindText(sql, 6, "");
            SqliteValues.bindNullableText(sql, 7, "Łódź");
            try (var row = sql.executeQuery()) {
                assertTrue(row.next());
                assertNull(SqliteValues.readNullableDateTime(row, 1));
                assertNull(SqliteValues.readNullableBoolean(row, 2));
                assertNull(SqliteValues.readNullableText(row, 3));
                assertThrows(SQLDataException.class, () -> SqliteValues.readDateTime(row, 1));
                assertThrows(SQLDataException.class, () -> SqliteValues.readBoolean(row, 2));
                assertThrows(SQLDataException.class, () -> SqliteValues.readText(row, 3));
                assertEquals(0, row.getObject(4));
                assertEquals(1, row.getObject(5));
                assertFalse(SqliteValues.readBoolean(row, 4));
                assertTrue(SqliteValues.readNullableBoolean(row, 5));
                assertEquals("", SqliteValues.readText(row, 6));
                assertEquals("Łódź", SqliteValues.readNullableText(row, 7));
            }
        }
    }

    @Test void rejectsNullRequiredArgumentsAndImplicitTextConversions() throws SQLException {
        try (var sql = db.prepareStatement("SELECT ?, x'30'")) {
            assertThrows(SQLDataException.class, () -> SqliteValues.bindText(sql, 1, null));
            assertThrows(SQLDataException.class, () -> SqliteValues.bindDateTime(sql, 1, null));
            sql.setInt(1, 0);
            try (var row = sql.executeQuery()) {
                assertTrue(row.next());
                assertThrows(SQLDataException.class, () -> SqliteValues.readDateTime(row, 1));
                assertThrows(SQLDataException.class, () -> SqliteValues.readText(row, 2));
            }
        }
    }

    @Test void rejectsNonBooleanStorageAndWideIntegers() throws SQLException {
        try (var sql = db.createStatement();
             var row = sql.executeQuery("SELECT -1, 2, 4294967297, '1', 1.0, x'01'")) {
            assertTrue(row.next());
            for (int i : new int[]{1, 2, 3, 4, 5, 6}) {
                var error = assertThrows(SQLDataException.class, () -> SqliteValues.readNullableBoolean(row, i));
                assertEquals(i <= 3 ? "22003" : "22005", error.getSQLState());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"0000-01-01 00:00:00", "2023-02-29 12:34:56", "2024-01-01 24:00:00",
            "2024-01-01 00:00:00.", "2024-01-01 00:00:00.12345678", "2024-01-01 00:00:00Z",
            "2024-01-01 00:00:00+02:00", "2024-01-01T00:00:00", ""})
    void rejectsMalformedDates(String text) throws SQLException {
        try (var sql = db.prepareStatement("SELECT ?")) {
            sql.setString(1, text);
            try (var row = sql.executeQuery()) {
                assertTrue(row.next());
                assertEquals("22007", assertThrows(SQLDataException.class,
                        () -> SqliteValues.readDateTime(row, 1)).getSQLState());
            }
        }
    }

    @Test void rejectsPrecisionLossAndDatesOutsideCoreRange() throws SQLException {
        try (var sql = db.prepareStatement("SELECT ?")) {
            for (var time : new LocalDateTime[]{LocalDateTime.of(0, 1, 1, 0, 0),
                    LocalDateTime.of(10000, 1, 1, 0, 0), LocalDateTime.of(2024, 1, 1, 0, 0, 0, 1)}) {
                assertEquals("22008", assertThrows(SQLDataException.class,
                        () -> SqliteValues.bindNullableDateTime(sql, 1, time)).getSQLState());
            }
        }
    }
}
