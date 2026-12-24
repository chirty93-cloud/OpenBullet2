package org.openbullet.settings;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.*;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** One authenticated archive. Version order never depends on the wall clock or file timestamps. */
public final class PreferenceHistory {
    public static final int DEFAULT_KEEP = 10;
    public static final int MIN_KEEP = 2;
    public static final int MAX_KEEP = 50;
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private final Path archive;
    private volatile boolean protectedMode;
    private final UiSettingsReader reader;

    PreferenceHistory(UserDataDirectoryProvider directories) {
        archive = directories.getPath("PreferenceHistory.enc");
        reader = new UiSettingsReader(directories);
        protectedMode = !Files.notExists(archive, NOFOLLOW_LINKS);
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
        if (!Files.notExists(archive, NOFOLLOW_LINKS)) protectedMode = true;
        return protectedMode;
    }

    public History read(char[] password) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            if (!Files.isRegularFile(archive, NOFOLLOW_LINKS) || Files.size(archive) > MAX_BYTES)
                throw new IOException("Invalid history file");
            byte[] plain = SettingsCipher.HISTORY.decrypt(SettingsFiles.read(archive), password);
            try {
                var root = CustomizationSettings.object(SettingsFiles.decode(plain));
                var versions = new ArrayList<Version>();
                var keys = fields(SettingsMigration.prepare("{\"GeneralSettings\":{}}").uiSettings()).keySet();
                for (var item : root.getAsJsonArray("versions")) {
                    var entry = item.getAsJsonObject();
                    long number = entry.get("number").getAsLong();
                    var values = new TreeMap<String, String>();
                    entry.getAsJsonObject("fields").entrySet().forEach(e -> values.put(e.getKey(), e.getValue().getAsString()));
                    if (!keys.equals(values.keySet()) || number < 1 ||
                            (!versions.isEmpty() && versions.getLast().number() <= number))
                        throw new IOException("Invalid version");
                    versions.add(new Version(number, Instant.parse(entry.get("created").getAsString()), values));
                }
                return new History(root.get("keep").getAsInt(), versions);
            } catch (RuntimeException invalid) {
                throw new IOException("Invalid history", invalid);
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        }
    }

    /** Explicit checkpoint. A changed retention limit is applied in the same atomic replacement. */
    public History checkpoint(char[] password, int keep) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            var previous = exists() ? read(password) : null;
            var next = append(previous, keep);
            byte[] bytes = encode(next, password);
            Files.createDirectories(archive.getParent());
            try (var pending = new SettingsFiles.PendingFile(archive, ByteBuffer.wrap(bytes))) {
                if (previous == null) pending.publishNew();
                else pending.commit();
            }
            protectedMode = true;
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
            if (plain.length + SettingsCipher.OVERHEAD > MAX_BYTES) throw new IOException("History too large");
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
                SettingsFiles.commitWithBackup(document, edited, archive, ByteBuffer.wrap(encode(next, password)));
            } catch (GeneralSecurityException ex) {
                throw new IOException("Cannot authenticate history", ex);
            }
        };
    }
}
