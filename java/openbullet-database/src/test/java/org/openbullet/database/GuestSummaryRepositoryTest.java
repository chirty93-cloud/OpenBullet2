package org.openbullet.database;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLDataException;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GuestSummaryRepositoryTest {
    @TempDir Path directory;

    @Test void worksWithoutAccessToPrivateColumns() throws Exception {
        var file = Files.createFile(directory.resolve("summary.db"));
        var database = new SqliteDatabase(file);
        database.transaction(db -> {
            try (var sql = db.createStatement()) {
                sql.execute("CREATE TABLE Guests(Id INTEGER PRIMARY KEY, Username TEXT, AccessExpiration TEXT)");
                sql.execute("""
                        INSERT INTO Guests VALUES(9, 'Łódź', '2025-01-02 03:04:05.0000001'),
                                                 (2, NULL, '0001-01-01 00:00:00')
                        """);
            }
            return null;
        });
        var before = Files.readAllBytes(file);
        var summaries = new GuestSummaryRepository(database);
        var first = new GuestEntity.Summary(2, null, LocalDateTime.of(1, 1, 1, 0, 0));
        var last = new GuestEntity.Summary(9, "Łódź", LocalDateTime.of(2025, 1, 2, 3, 4, 5, 100));
        assertEquals(List.of(first, last), summaries.getAll());
        assertEquals(last, summaries.get(9).orElseThrow());
        assertTrue(summaries.get(3).isEmpty());
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test void invalidDateCannotProducePartialResults() throws Exception {
        var database = new SqliteDatabase(Files.createFile(directory.resolve("invalid.db")));
        database.transaction(db -> {
            try (var sql = db.createStatement()) {
                sql.execute("CREATE TABLE Guests(Id INTEGER PRIMARY KEY, Username TEXT, AccessExpiration TEXT)");
                sql.execute("INSERT INTO Guests VALUES (1,NULL,'2024-01-01 00:00:00'),(2,NULL,'invalid')");
            }
            return null;
        });
        var summaries = new GuestSummaryRepository(database);
        assertThrows(SQLDataException.class, summaries::getAll);
        assertThrows(SQLDataException.class, () -> summaries.get(2));
    }
}
