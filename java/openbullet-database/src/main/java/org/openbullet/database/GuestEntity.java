package org.openbullet.database;

import java.time.LocalDateTime;
import java.util.Objects;

/** Detached local Guests row. Use summary() for administrative display. */
public final class GuestEntity extends Entity {
    private String username;
    private LocalDateTime accessExpiration = LocalDateTime.of(1, 1, 1, 0, 0);
    private transient String passwordHash;
    private transient String allowedAddresses;

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public LocalDateTime getAccessExpiration() {
        return accessExpiration;
    }

    public void setAccessExpiration(LocalDateTime accessExpiration) {
        this.accessExpiration = Objects.requireNonNull(accessExpiration);
    }

    // Keep opaque storage fields out of JavaBean getters and the public projection.
    String passwordHash() {
        return passwordHash;
    }

    void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    String allowedAddresses() {
        return allowedAddresses;
    }

    void setAllowedAddresses(String allowedAddresses) {
        this.allowedAddresses = allowedAddresses;
    }

    public record Summary(int id, String username, LocalDateTime accessExpiration) {}

    public Summary summary() {
        return new Summary(getId(), username, accessExpiration);
    }
}
