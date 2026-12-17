package org.openbullet.database;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Exact SQLite schema baseline. Application rows and SQLite page locations are excluded. */
public record DatabaseSchema(int applicationId, int userVersion, String ddlSha256, List<String> migrations) {
    public DatabaseSchema {
        if (ddlSha256.length() != 64 || !ddlSha256.chars().allMatch(HexFormat::isHexDigit)) {
            throw new IllegalArgumentException("Expected a SHA-256 digest");
        }
        ddlSha256 = ddlSha256.toLowerCase(java.util.Locale.ROOT);
        migrations = List.copyOf(migrations);
    }

    private static int integer(Statement sql, String pragma) throws SQLException {
        try (var rows = sql.executeQuery(pragma)) {
            if (!rows.next()) throw new SQLException("Missing SQLite metadata");
            return rows.getInt(1);
        }
    }

    static DatabaseSchema read(Statement sql) throws SQLException {
        int applicationId = integer(sql, "PRAGMA application_id");
        int userVersion = integer(sql, "PRAGMA user_version");
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }

        boolean history = false;
        try (var rows = sql.executeQuery("""
                SELECT type, name, tbl_name, sql FROM main.sqlite_schema
                WHERE name NOT GLOB 'sqlite_*' ORDER BY type, name
                """)) {
            while (rows.next()) {
                if ("table".equals(rows.getString(1)) && "__EFMigrationsHistory".equals(rows.getString(2))) {
                    history = true;
                }
                // Prefix each UTF-8 field with its byte length so embedded separators are unambiguous.
                for (int i = 1; i <= 4; i++) {
                    String value = rows.getString(i);
                    if (value == null) throw new SQLException("Missing SQLite schema definition");
                    byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                    digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                    digest.update(bytes);
                }
            }
        }
        var migrations = new ArrayList<String>();
        if (history) {
            try (var rows = sql.executeQuery("""
                    SELECT h.MigrationId FROM main.__EFMigrationsHistory AS h
                    ORDER BY h.MigrationId COLLATE BINARY
                    """)) {
                while (rows.next()) {
                    String id = rows.getString(1);
                    if (id == null || id.isBlank()) throw new SQLException("Invalid EF migration ID");
                    migrations.add(id);
                }
            }
        }
        return new DatabaseSchema(applicationId, userVersion, HexFormat.of().formatHex(digest.digest()), migrations);
    }

    void requireMatch(DatabaseSchema actual) throws SQLException {
        if (applicationId != actual.applicationId) throw new SQLException("SQLite application_id mismatch");
        if (userVersion != actual.userVersion) throw new SQLException("SQLite user_version mismatch");
        if (!migrations.equals(actual.migrations)) throw new SQLException("EF migration history mismatch");
        if (!ddlSha256.equals(actual.ddlSha256)) throw new SQLException("SQLite schema definition mismatch");
    }
}
