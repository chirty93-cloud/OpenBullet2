package org.openbullet.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openbullet.database.DatabaseBackup;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "EMPTY_CORE_FIXTURES", matches = ".+")
class EmptyCoreTest {
    private final Path fixtures = Path.of(System.getenv("EMPTY_CORE_FIXTURES"));

    @Test void rehearsesTwoIndependentEfCoreDatabases(@TempDir Path root) throws Exception {
        checkCurrent(root, fixtures.resolve("source.db"));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4})
    void requiresCompletedUpgrade(int stage, @TempDir Path root) throws Exception {
        var reference = fixtures.resolve("reference.db");
        var intermediate = fixtures.resolve("stage-" + stage + ".db");
        var current = DatabaseBackup.inspectSchema(reference);
        assertEquals(current.migrations().subList(0, stage),
                DatabaseBackup.inspectSchema(intermediate).migrations());

        var input = Files.copy(intermediate, root.resolve("old.db"));
        var baseline = Files.copy(reference, root.resolve("reference.db"));
        var settings = Files.writeString(root.resolve("old.json"), "{\"GeneralSettings\":{}}");
        var work = Files.createDirectory(root.resolve("old-work"));
        assertThrows(SQLException.class, () -> MigrationRehearsal.run(settings, input, baseline, work));
        assertEquals(-1L, Files.mismatch(intermediate, input));
        assertEquals(-1L, Files.mismatch(reference, baseline));
        assertEmpty(work);

        checkCurrent(root, fixtures.resolve("resumed-" + stage + ".db"));
    }

    private void checkCurrent(Path root, Path source) throws Exception {
        var reference = fixtures.resolve("reference.db");
        var schema = DatabaseBackup.inspectSchema(reference);
        assertEquals(5, schema.migrations().size());
        assertEquals(schema, DatabaseBackup.inspectSchema(source));

        var input = Files.copy(source, root.resolve("input.db"));
        var baseline = Files.copy(reference, root.resolve("baseline.db"));
        var settings = Files.writeString(root.resolve("settings.json"), "{\"GeneralSettings\":{}}");
        var work = Files.createDirectory(root.resolve("work"));
        var report = MigrationRehearsal.run(settings, input, baseline, work);

        assertEquals(9, report.tableCount());
        assertEquals(5, report.rowCount());
        assertEquals(-1L, Files.mismatch(source, input));
        assertEquals(-1L, Files.mismatch(reference, baseline));
        assertEmpty(work);
    }

    private static void assertEmpty(Path work) throws java.io.IOException {
        try (var files = Files.list(work)) {
            assertEquals(List.of(), files.toList());
        }
    }
}
