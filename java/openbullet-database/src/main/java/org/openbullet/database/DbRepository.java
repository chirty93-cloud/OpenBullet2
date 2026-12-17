package org.openbullet.database;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;

/** Single-table repository for an INTEGER PRIMARY KEY named Id and explicit scalar columns. */
public abstract class DbRepository<T extends Entity> implements IRepository<T> {
    private final SqliteDatabase database;
    private final String select;
    private final String insert;
    private final String update;
    private final String delete;
    private final int keyIndex;
    private final int resultKeyIndex;

    protected DbRepository(SqliteDatabase database, String table, String... columns) {
        this(database, table, List.of(columns), List.of());
    }

    /** Read-only columns follow writable fields in results and never enter INSERT or UPDATE. */
    protected DbRepository(SqliteDatabase database, String table, List<String> columns, List<String> readOnly) {
        this.database = Objects.requireNonNull(database);
        if (columns.isEmpty()) throw new IllegalArgumentException("Expected mapped columns");
        var names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.add("Id");
        var fields = new ArrayList<String>();
        for (String column : columns) {
            if (!names.add(column)) throw new IllegalArgumentException("Duplicate or reserved column");
            fields.add(identifier(column));
        }
        String target = identifier(table);
        String projection = String.join(", ", fields) + ", [Id]";
        keyIndex = fields.size() + 1;
        var selected = new ArrayList<>(fields);
        for (String column : readOnly) {
            if (!names.add(column)) throw new IllegalArgumentException("Duplicate or reserved column");
            selected.add(identifier(column));
        }
        resultKeyIndex = selected.size() + 1;
        select = "SELECT " + String.join(", ", selected) + ", [Id] FROM " + target;
        insert = "INSERT INTO " + target + " (" + projection + ") VALUES ("
                + String.join(", ", Collections.nCopies(keyIndex, "?")) + ") RETURNING [Id]";
        update = "UPDATE " + target + " SET " + String.join("=?, ", fields) + "=? WHERE [Id]=?";
        delete = "DELETE FROM " + target + " WHERE [Id]=?";
    }

    private static String identifier(String name) {
        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) throw new IllegalArgumentException("Invalid SQL identifier");
        return "[" + name + "]";
    }

    /** Return a fresh instance. Fields start at index 1 in constructor order. The base assigns Id. */
    protected abstract T readFields(ResultSet row) throws SQLException;

    /** Bind all writable parameters in constructor order starting at index 1. */
    protected abstract void bindFields(PreparedStatement sql, T entity) throws SQLException;

    private T read(ResultSet row) throws SQLException {
        T entity = readFields(row);
        entity.setId(EntityIds.read(row, resultKeyIndex));
        return entity;
    }

    @Override public Optional<T> get(int id) throws SQLException {
        checkCancellation();
        return database.read(db -> {
            try (var sql = db.prepareStatement(select + " WHERE [Id]=?")) {
                EntityIds.bind(sql, 1, id);
                try (var rows = sql.executeQuery()) {
                    return rows.next() ? Optional.of(read(rows)) : Optional.empty();
                }
            }
        });
    }

    @Override public List<T> getAll() throws SQLException {
        checkCancellation();
        return database.read(db -> {
            var result = new ArrayList<T>();
            try (var sql = db.prepareStatement(select + " ORDER BY [Id]"); var rows = sql.executeQuery()) {
                while (rows.next()) {
                    checkCancellation();
                    result.add(read(rows));
                }
            }
            return List.copyOf(result);
        });
    }

    @Override public void addAll(Iterable<? extends T> entities) throws SQLException {
        write(entities, Operation.ADD);
    }

    @Override public void updateAll(Iterable<? extends T> entities) throws SQLException {
        write(entities, Operation.UPDATE);
    }

    @Override public void deleteAll(Iterable<? extends T> entities) throws SQLException {
        write(entities, Operation.DELETE);
    }

    private enum Operation { ADD, UPDATE, DELETE }

    private static void checkCancellation() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException("Repository operation interrupted");
    }

    private synchronized void write(Iterable<? extends T> entities, Operation operation) throws SQLException {
        checkCancellation();
        var iterator = entities.iterator();
        if (!iterator.hasNext()) return;
        String statement = switch (operation) {
            case ADD -> insert;
            case UPDATE -> update;
            case DELETE -> delete;
        };
        var generated = new IdentityHashMap<T, Integer>();
        database.transaction(db -> {
            try (var sql = db.prepareStatement(statement)) {
                do {
                    checkCancellation();
                    T entity = Objects.requireNonNull(iterator.next());
                    sql.clearParameters();
                    if (operation != Operation.DELETE) bindFields(sql, entity);
                    if (operation == Operation.ADD) {
                        insertRow(sql, entity, generated);
                    } else {
                        EntityIds.bind(sql, operation == Operation.DELETE ? 1 : keyIndex, entity.getId());
                        if (sql.executeUpdate() != 1) throw new SQLException("Expected one affected row", "02000");
                    }
                } while (iterator.hasNext());
                checkCancellation();
            }
            return null;
        });
        // Do not publish IDs if a later row or the commit itself failed.
        generated.forEach(Entity::setId);
    }

    private void insertRow(PreparedStatement sql, T entity, IdentityHashMap<T, Integer> generated)
            throws SQLException {
        if (generated.containsKey(entity)) throw new IllegalArgumentException("Repeated new entity");
        int id = entity.getId();
        // NULL in an INTEGER PRIMARY KEY asks SQLite to allocate a row ID.
        EntityIds.bindNullable(sql, keyIndex, id == 0 ? null : id);
        try (var rows = sql.executeQuery()) {
            if (!rows.next()) throw new SQLException("Insert returned no key");
            int assigned = EntityIds.read(rows, 1);
            if (id == 0) generated.put(entity, assigned);
        }
    }
}
