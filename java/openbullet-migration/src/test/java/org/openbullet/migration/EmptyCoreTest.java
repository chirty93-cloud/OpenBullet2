package org.openbullet.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.openbullet.database.DatabaseBackup;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "EMPTY_CORE_FIXTURES", matches = ".+")
class EmptyCoreTest {
    @Test void rehearsesTwoIndependentEfCoreDatabases(@TempDir Path root) throws Exception {
        var fixtures = Path.of(System.getenv("EMPTY_CORE_FIXTURES"));
        var source = fixtures.resolve("source.db");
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
        try (var files = Files.list(work)) {
            assertEquals(List.of(), files.toList());
        }
    }
}
