package org.openbullet.migration;

import org.openbullet.database.SqliteDatabase;
import org.openbullet.migration.ApplicationBootstrap.Host;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/** Local diagnostic events have no free-text fields, exception messages or configuration values. */
public final class ApplicationDiagnostics {
    public enum Level {
        TRACE, DEBUG, INFORMATION, WARNING, ERROR, CRITICAL, NONE;

        static Level parse(String value) {
            if (value == null) return INFORMATION;
            return switch (value.strip().toUpperCase(Locale.ROOT)) {
                case "TRACE", "VERBOSE" -> TRACE;
                case "DEBUG" -> DEBUG;
                case "INFORMATION" -> INFORMATION;
                case "WARNING" -> WARNING;
                case "ERROR" -> ERROR;
                case "CRITICAL", "FATAL" -> CRITICAL;
                case "NONE" -> NONE;
                default -> throw new IllegalArgumentException("Invalid application log level");
            };
        }
    }

    public enum Stage { CONFIGURATION, SETTINGS, DATABASE, STARTUP }
    public enum Code {
        CONFIGURED, SETTINGS_LOADED, CHECKS_PASSED, INTEGRITY_VIOLATIONS, READY,
        MISSING_FILE, ACCESS_DENIED, IO_ERROR, INVALID_INPUT, DATABASE_ERROR, UNEXPECTED
    }

    public record Event(Host host, Stage stage, Level level, Code code, SqliteDatabase.Failure databaseFailure) {}

    private final Host host;
    private final Level minimum;
    private final Consumer<Event> sink;

    ApplicationDiagnostics(Host host, Level minimum, Consumer<Event> sink) {
        this.host = Objects.requireNonNull(host);
        this.minimum = Objects.requireNonNull(minimum);
        this.sink = Objects.requireNonNull(sink);
    }

    static void log(Event event) {
        var level = switch (event.level()) {
            case TRACE -> System.Logger.Level.TRACE;
            case DEBUG -> System.Logger.Level.DEBUG;
            case INFORMATION -> System.Logger.Level.INFO;
            case WARNING -> System.Logger.Level.WARNING;
            case ERROR, CRITICAL -> System.Logger.Level.ERROR;
            case NONE -> System.Logger.Level.OFF;
        };
        System.getLogger("org.openbullet.migration").log(level, event.toString());
    }

    void emit(Stage stage, Level level, Code code) {
        send(new Event(host, stage, level, code, null));
    }

    void failed(Stage stage, Exception failure) {
        Code code = switch (failure) {
            case NoSuchFileException ignored -> Code.MISSING_FILE;
            case AccessDeniedException ignored -> Code.ACCESS_DENIED;
            case SecurityException ignored -> Code.ACCESS_DENIED;
            case IOException ignored -> Code.IO_ERROR;
            case IllegalArgumentException ignored -> Code.INVALID_INPUT;
            case SQLException ignored -> Code.DATABASE_ERROR;
            default -> Code.UNEXPECTED;
        };
        var detail = failure instanceof SQLException sql ? SqliteDatabase.classify(sql) : null;
        send(new Event(host, stage, code == Code.UNEXPECTED ? Level.CRITICAL : Level.ERROR, code, detail));
    }

    private void send(Event event) {
        if (event.level().compareTo(minimum) < 0) return;
        try {
            sink.accept(event);
        } catch (RuntimeException ignored) {
            // Diagnostics must not replace the operation's result or original exception.
        }
    }
}
