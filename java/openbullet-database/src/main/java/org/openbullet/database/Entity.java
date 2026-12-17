package org.openbullet.database;

/** Core's mutable Int32 key. Equality and hashing retain object identity when the key changes. */
public class Entity {
    private int id;

    public final int getId() {
        return id;
    }

    public final void setId(int id) {
        this.id = id;
    }
}
