package org.openbullet.settings;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.*;

/** One authenticated archive. Version order never depends on the wall clock or file timestamps. */
public final class PreferenceHistory {
    public static final int DEFAULT_KEEP = 10;
    public static final int MIN_KEEP = 2;
    public static final int MAX_KEEP = 50;
    private final HistoryArchive archive;
    private volatile boolean protectedMode;
    private final UiSettingsReader reader;

    PreferenceHistory(UserDataDirectoryProvider directories) {
        archive = new HistoryArchive(directories.getPath("PreferenceHistory.enc"));
        reader = new UiSettingsReader(directories);
        protectedMode = archive.exists();
    }

    public record Version(long number, Instant created, Map<String, String> fields) {
        public Version { fields = Map.copyOf(fields); }
        @Override public String toString() { return "#" + number + " · " + created; }
    }

    public record History(int keep, List<Version> versions) {
        public History {
            versions = List.copyOf(versions);
            if (keep < MIN_KEEP || keep > MAX_KEEP || versions.isEmpty() || versions.size() > keep)
                throw new IllegalArgumentException("Invalid preference history");
        }
    }

    public static Map<String, String> fields(UiSettings ui) {
        var result = new TreeMap<>(ui.desktop().colors());
        var p = ui.preferences();
        result.put("Culture", p.culture());
        result.put("WarnConfigNotSaved", Boolean.toString(p.warnConfigNotSaved()));
        result.put("WarnDangerousConfig", Boolean.toString(p.warnDangerousConfig()));
        result.put("UpdateChannel", Integer.toString(p.updateChannelCode()));
        result.put("Theme", ui.theme());
        result.put("WordWrap", Boolean.toString(ui.desktop().wordWrap()));
        return Map.copyOf(result);
    }

    /** A disappearing archive must not silently switch a running editor back to plain backups. */
    public boolean exists() {
        if (archive.exists()) protectedMode = true;
        return protectedMode;
    }

    public History read(char[] password) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            var result = archive.recover(password);
            protectedMode = true;
            return result;
        }
    }

    static History decode(byte[] bytes, char[] password) throws IOException, GeneralSecurityException {
        byte[] plain = SettingsCipher.HISTORY.decrypt(bytes, password);
        try {
            var root = CustomizationSettings.object(SettingsFiles.decode(plain));
            if (!root.keySet().equals(Set.of("keep", "versions")) || !root.getAsJsonPrimitive("keep").isNumber())
                throw new IOException("Invalid history header");
            int keep = root.get("keep").getAsBigDecimal().intValueExact();
            var items = root.getAsJsonArray("versions");
            if (items.size() > MAX_KEEP) throw new IOException("Too many versions");
            var versions = new ArrayList<Version>();
            var keys = fields(SettingsMigration.prepare("{\"GeneralSettings\":{}}").uiSettings()).keySet();
            for (var item : items) {
                var entry = item.getAsJsonObject();
                if (!entry.keySet().equals(Set.of("fields", "number", "created"))
                        || !entry.getAsJsonPrimitive("number").isNumber())
                    throw new IOException("Invalid version header");
                long number = entry.get("number").getAsBigDecimal().longValueExact();
                var values = new TreeMap<String, String>();
                for (var field : entry.getAsJsonObject("fields").entrySet()) {
                    if (!field.getValue().getAsJsonPrimitive().isString()) throw new IOException("Invalid field");
                    values.put(field.getKey(), field.getValue().getAsString());
                }
                if (!keys.equals(values.keySet()) || number < 1 || number == Long.MAX_VALUE ||
                        (!versions.isEmpty() && versions.getLast().number() <= number))
                    throw new IOException("Invalid version");
                for (var key : List.of("WordWrap", "WarnConfigNotSaved", "WarnDangerousConfig")) {
                    if (!Set.of("true", "false").contains(values.get(key))) throw new IOException("Invalid flag");
                }
                Integer.parseInt(values.get("UpdateChannel"));
                versions.add(new Version(number, Instant.parse(entry.get("created").getAsString()), values));
            }
            return new History(keep, versions);
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid history", invalid);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    public History changePassword(char[] current, char[] replacement) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            var history = read(current);
            if (Arrays.equals(current, replacement)) throw new IllegalArgumentException("Password unchanged");
            publish(history, replacement, true);
            return history;
        }
    }

    public History exportArchive(Path target, char[] password) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            archive.requireExternal(target);
            var history = read(password);
            var bytes = encode(history, password);
            try (var file = new SettingsFiles.PendingFile(target.toAbsolutePath(), ByteBuffer.wrap(bytes))) {
                if (!history.equals(decode(HistoryArchive.read(file.temporaryPath()), password)))
                    throw new IOException("Export verification failed");
                file.publishNew();
            }
            return history;
        }
    }

    /** Imported versions are appended in their original order with fresh local sequence numbers. */
    public History importArchive(Path source, char[] sourcePassword, char[] localPassword)
            throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            archive.requireExternal(source);
            var incoming = decode(HistoryArchive.read(source), sourcePassword);
            if (!exists()) {
                publish(incoming, sourcePassword, false);
                return incoming;
            }
            var local = read(localPassword);
            var versions = new ArrayList<>(local.versions());
            var newest = incoming.versions().subList(0, Math.min(local.keep(), incoming.versions().size()));
            if (newest.stream().allMatch(entry -> versions.stream().anyMatch(v -> sameSnapshot(v, entry))))
                return local;
            // Keep overlapping snapshots in the incoming batch so pruning cannot make a repeat
            // import reintroduce a just-evicted duplicate.
            long id = versions.getFirst().number();
            for (var entry : newest.reversed()) {
                versions.removeIf(v -> sameSnapshot(v, entry));
                id = Math.incrementExact(id);
                versions.addFirst(new Version(id, entry.created(), entry.fields()));
            }
            var merged = new History(local.keep(), versions.subList(0, Math.min(local.keep(), versions.size())));
            publish(merged, localPassword, true);
            return merged;
        }
    }

    private static boolean sameSnapshot(Version left, Version right) {
        return left.created().equals(right.created()) && left.fields().equals(right.fields());
    }

    private void publish(History history, char[] password, boolean replace) throws IOException, GeneralSecurityException {
        archive.publish(encode(history, password), history, password, replace);
        protectedMode = true;
    }

    /** Explicit checkpoint. A changed retention limit is applied in the same atomic replacement. */
    public History checkpoint(char[] password, int keep) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            var previous = exists() ? read(password) : null;
            var next = append(previous, keep);
            publish(next, password, previous != null);
            return next;
        }
    }

    private History append(History previous, int keep) throws IOException {
        if (keep < MIN_KEEP || keep > MAX_KEEP) throw new IllegalArgumentException("Invalid retention");
        var versions = new ArrayList<Version>();
        if (previous != null) versions.addAll(previous.versions());
        var current = fields(reader.load());
        if (versions.isEmpty() || !versions.getFirst().fields().equals(current)) {
            long id = versions.isEmpty() ? 1 : Math.incrementExact(versions.getFirst().number());
            versions.addFirst(new Version(id, Instant.now(), current));
        }
        return new History(keep, versions.subList(0, Math.min(keep, versions.size())));
    }

    private static byte[] encode(History history, char[] password) throws GeneralSecurityException, IOException {
        var root = new JsonObject();
        root.addProperty("keep", history.keep());
        var versions = new JsonArray();
        for (var version : history.versions()) {
            var entry = new JsonObject();
            entry.addProperty("number", version.number());
            entry.addProperty("created", version.created().toString());
            var values = new JsonObject();
            version.fields().forEach(values::addProperty);
            entry.add("fields", values);
            versions.add(entry);
        }
        root.add("versions", versions);
        byte[] plain = root.toString().getBytes(StandardCharsets.UTF_8);
        try {
            if (plain.length + SettingsCipher.OVERHEAD > HistoryArchive.MAX_BYTES) throw new IOException("History too large");
            return SettingsCipher.HISTORY.encrypt(plain, password);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    // Called under SettingsFiles.LOCK after validating the edit and before publishing either file.
    SettingsFiles.Backup backup(char[] password) {
        return (document, edited, legacy, previous) -> {
            if (password == null && !exists()) {
                SettingsFiles.commitWithBackup(document, edited, legacy, previous);
                return;
            }
            try {
                var history = read(password);
                var next = append(history, history.keep());
                try (var settings = new SettingsFiles.PendingFile(document, edited)) {
                    if (!next.equals(history)) publish(next, password, true);
                    settings.commit();
                }
            } catch (GeneralSecurityException ex) {
                throw new IOException("Cannot authenticate history", ex);
            }
        };
    }
}
