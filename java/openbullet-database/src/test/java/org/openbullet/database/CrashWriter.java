package org.openbullet.database;

import java.nio.file.Path;
import java.sql.DriverManager;

/** Only launched in a disposable child JVM by DatabaseRecoveryTest. */
public final class CrashWriter {
    static final int BEFORE_COMMIT = 71;
    static final int AFTER_COMMIT = 72;

    public static void main(String[] args) throws Exception {
        Path file = Path.of("recovery.db").toAbsolutePath();
        // Keep WAL open across transaction() closing its connection, preventing a last-close checkpoint.
        try (var keeper = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=rw")) {
            try (var sql = keeper.createStatement()) {
                sql.executeQuery("SELECT count(*) FROM notes").close();
            }
            new SqliteDatabase(file).transaction(db -> {
                try (var sql = db.createStatement()) {
                    // Force dirty pages out of the cache before the process disappears.
                    sql.execute("PRAGMA cache_size=5");
                    sql.execute("PRAGMA cache_spill=ON");
                    sql.execute("UPDATE notes SET revision=2, payload=zeroblob(4097)");
                    sql.execute("INSERT INTO notes VALUES(201, 1, 2, zeroblob(4097))");
                    if (args[0].equals("before")) Runtime.getRuntime().halt(BEFORE_COMMIT);
                }
                return null;
            });
            Runtime.getRuntime().halt(AFTER_COMMIT);
        }
    }
}
