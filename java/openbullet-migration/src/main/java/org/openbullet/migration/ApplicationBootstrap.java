package org.openbullet.migration;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.MalformedJsonException;
import org.openbullet.database.DatabaseSchema;
import org.openbullet.migration.ApplicationDiagnostics.Code;
import org.openbullet.migration.ApplicationDiagnostics.Event;
import org.openbullet.migration.ApplicationDiagnostics.Level;
import org.openbullet.migration.ApplicationDiagnostics.Stage;
import org.openbullet.settings.UiSettingsReader;
import org.openbullet.settings.UserDataDirectoryProvider;
import org.openbullet.settings.UserDataSettingsOptions;

import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;

/** Startup for the local read-only application service. No global working-directory changes. */
public final class ApplicationBootstrap {
    public enum Host { NATIVE, WEB }

    /** The initial read validates the selected files before exposing the service. */
    public record Started(ApplicationService service, ApplicationService.Snapshot initial) {}

    private static final String FOLDER = "Settings:UserDataFolder";
    private static final String CONNECTION = "ConnectionStrings:DefaultConnection";

    private static final String LOGGING = "Logging:LogLevel:Default";
    private static final String SERILOG = "Serilog:MinimumLevel:Default";

    private ApplicationBootstrap() {}

    /** Resolve only Settings:UserDataFolder. No database, schema or logging configuration is needed. */
    public static UiSettingsReader settings(Host host, Path base) throws IOException {
        return settings(host, base, System.getenv());
    }

    public static UiSettingsReader settings(Host host, Path base, Map<String, String> environment) throws IOException {
        var values = configuration(host, base, environment, Scope.UI);
        return new UiSettingsReader(directories(base, values.get(FOLDER)));
    }

    public static Started start(Host host, Path base, DatabaseSchema expected) throws IOException, SQLException {
        return start(host, base, expected, System.getenv());
    }

    /** Explicit environment for embedded hosts and tests. Only supported keys are retained. */
    public static Started start(Host host, Path base, DatabaseSchema expected, Map<String, String> environment)
            throws IOException, SQLException {
        return start(host, base, expected, environment, ApplicationDiagnostics::log);
    }

    public static Started start(Host host, Path base, DatabaseSchema expected, Map<String, String> environment,
                                Consumer<Event> sink) throws IOException, SQLException {
        return prepare(host, base, environment, sink).start(expected);
    }

    /** Resolve host paths once for diagnostics and a later offline backup. */
    public static Prepared prepare(Host host, Path base) throws IOException {
        return prepare(host, base, System.getenv());
    }

    public static Prepared prepare(Host host, Path base, Map<String, String> environment) throws IOException {
        return prepare(host, base, environment, ApplicationDiagnostics::log);
    }

    /** The selected paths stay fixed. Their contents can change. */
    public static final class Prepared {
        private final UserDataDirectoryProvider directories;
        private final Path database;
        private final ApplicationDiagnostics diagnostics;

        private Prepared(UserDataDirectoryProvider directories, Path database, ApplicationDiagnostics diagnostics) {
            this.directories = directories;
            this.database = database;
            this.diagnostics = diagnostics;
        }

        Path database() { return database; }

        /** Stop all writers before creating the three archives. */
        public BackupSession createBackup(Path destination, PrivateKey signingKey,
                                          char[] settingsPassword, char[] databasePassword, char[] themesPassword)
                throws IOException, GeneralSecurityException, SQLException {
            return BackupSession.create(directories.rootPath(), database, destination, signingKey,
                    settingsPassword, databasePassword, themesPassword);
        }

        public Started start(DatabaseSchema expected) throws IOException, SQLException {
            var service = new ApplicationService(directories, database, expected, diagnostics);
            var initial = service.load();
            if (initial.administration().integrity().valid()) {
                diagnostics.emit(Stage.STARTUP, Level.INFORMATION, Code.READY);
            }
            return new Started(service, initial);
        }

        @Override public String toString() { return "Prepared"; }
    }

    static Prepared prepare(Host host, Path base, Map<String, String> environment, Consumer<Event> sink)
            throws IOException {
        var diagnostics = new ApplicationDiagnostics(host, Level.INFORMATION, sink);
        try {
            var values = configuration(host, base, environment, Scope.FULL);
            String level = values.getOrDefault(LOGGING, values.get(SERILOG));
            diagnostics = new ApplicationDiagnostics(host, Level.parse(level), sink);
            var directories = directories(base, values.get(FOLDER));
            var database = switch (host) {
                case NATIVE -> directories.nativeDatabase();
                case WEB -> directories.webDatabase(values.get(CONNECTION));
            };
            diagnostics.emit(Stage.CONFIGURATION, Level.DEBUG, Code.CONFIGURED);
            return new Prepared(directories, database, diagnostics);
        } catch (IOException | RuntimeException failure) {
            diagnostics.failed(Stage.CONFIGURATION, failure);
            throw failure;
        }
    }

    private static Map<String, String> configuration(Host host, Path base, Map<String, String> environment, Scope scope)
            throws IOException {
        Path root = base.toAbsolutePath();
        var values = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        try {
            readFile(root.resolve("appsettings.json"), values, scope);
        } catch (NoSuchFileException missing) {
            if (host == Host.NATIVE) throw missing;
        }
        var overrides = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        environment.forEach((name, value) -> {
            String key = name.replace("__", ":");
            if (scope.supported(key)) put(overrides, key, Objects.requireNonNull(value));
        });
        if (overrides.containsKey(SERILOG)) values.remove(LOGGING);
        values.putAll(overrides);
        return values;
    }

    private static UserDataDirectoryProvider directories(Path base, String folder) {
        try {
            return new UserDataDirectoryProvider(base, new UserDataSettingsOptions(folder));
        } catch (InvalidPathException invalid) {
            throw new IllegalArgumentException("Invalid Settings:UserDataFolder");
        }
    }

    private enum Scope {
        UI, FULL;

        boolean supported(String key) {
            return FOLDER.equalsIgnoreCase(key) || this == FULL && (CONNECTION.equalsIgnoreCase(key)
                    || LOGGING.equalsIgnoreCase(key) || SERILOG.equalsIgnoreCase(key));
        }

        boolean section(String key) {
            return key.equalsIgnoreCase("Settings") || this == FULL && (key.equalsIgnoreCase("ConnectionStrings")
                    || key.equalsIgnoreCase("Logging") || key.equalsIgnoreCase("Logging:LogLevel")
                    || key.equalsIgnoreCase("Serilog") || key.equalsIgnoreCase("Serilog:MinimumLevel"));
        }
    }

    private static void put(Map<String, String> values, String key, String value) {
        if (values.containsKey(key)) throw new IllegalArgumentException("Duplicate startup setting");
        values.put(key, value);
    }

    private static void readFile(Path file, Map<String, String> values, Scope scope) throws IOException {
        if (Files.isSymbolicLink(file)) throw new IOException("Refusing to read an appsettings.json symlink");
        try (var json = new JsonReader(Files.newBufferedReader(file))) {
            json.setStrictness(Strictness.STRICT);
            readObject(json, "", values, scope);
            if (json.peek() != JsonToken.END_DOCUMENT) throw new IllegalArgumentException("Extra JSON input");
        } catch (MalformedJsonException | EOFException | CharacterCodingException | IllegalStateException invalid) {
            // Parser messages can include configuration data.
            throw new IllegalArgumentException("Invalid appsettings.json");
        }
    }

    private static void readObject(JsonReader json, String prefix, Map<String, String> values, Scope scope) throws IOException {
        if (json.peek() != JsonToken.BEGIN_OBJECT) throw new IllegalArgumentException("Expected a JSON object");
        json.beginObject();
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        while (json.hasNext()) {
            String name = json.nextName();
            if (!names.add(name)) throw new IllegalArgumentException("Duplicate configuration key");
            String key = prefix + name;
            if (scope.section(key)) {
                readObject(json, key + ":", values, scope);
            } else if (scope.supported(key)) {
                if (json.peek() == JsonToken.NULL) {
                    json.nextNull();
                    put(values, key, null);
                } else if (json.peek() == JsonToken.STRING) {
                    put(values, key, json.nextString());
                } else {
                    throw new IllegalArgumentException("Expected a string or null for a startup setting");
                }
            } else {
                json.skipValue();
            }
        }
        json.endObject();
    }
}
