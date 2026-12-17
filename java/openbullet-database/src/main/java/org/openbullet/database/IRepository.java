package org.openbullet.database;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** Synchronous, detached JDBC entities. Each bulk mutation is a single transaction. */
public interface IRepository<T extends Entity> {
    default void add(T entity) throws SQLException {
        addAll(List.of(entity));
    }

    void addAll(Iterable<? extends T> entities) throws SQLException;

    Optional<T> get(int id) throws SQLException;

    List<T> getAll() throws SQLException;

    default void update(T entity) throws SQLException {
        updateAll(List.of(entity));
    }

    void updateAll(Iterable<? extends T> entities) throws SQLException;

    default void delete(T entity) throws SQLException {
        deleteAll(List.of(entity));
    }

    void deleteAll(Iterable<? extends T> entities) throws SQLException;

    /** Explicit foreign key for a related entity. Existence is enforced by the SQL constraint. */
    default int attach(Entity related) {
        if (related.getId() == 0) throw new IllegalArgumentException("Expected an assigned reference ID");
        return related.getId();
    }
}
