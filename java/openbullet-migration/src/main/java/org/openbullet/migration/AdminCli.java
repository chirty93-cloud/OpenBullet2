package org.openbullet.migration;

import com.google.gson.JsonObject;
import org.openbullet.info.ApplicationInfo;
import org.openbullet.info.ReleaseNotes;
import org.openbullet.info.ReleaseExport;
import org.openbullet.reporting.CheckReport;
import org.openbullet.reporting.ReportHistory;
import org.openbullet.reporting.ReportDocument;
import org.openbullet.database.CoreIntegrityRepository;
import org.openbullet.database.DatabaseBackup;
import org.openbullet.database.SqliteDatabase;
import org.openbullet.migration.ApplicationBootstrap.Host;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Local diagnostics. Only allow-listed status fields are emitted on stdout. */
public final class AdminCli {
    private static final String HELP = """
            Usage:
              --version | --license
              changelog [--list | <version> | --search <text>]
              changelog --between <from> <to> [--list | --search <text>]
              changelog --between <from> <to> [--search <text>] --export <new.md|new.html|new.pdf>
                Changes after <from> through <to>, newest first.
                Export accepts a path or a percent-encoded local file:/// URI.
              config <native|web> <base-directory>
              diagnose <native|web> <base-directory> <trusted-reference.db> [--export <file>]
              report <native|web> <base-directory> <trusted-reference.db> [--history <directory> [--keep <count>]] [--export <file>]
              history <directory>
              verify-history <directory>
              compare <before.json> <after.json>
              integrity <database.db> <trusted-reference.db> [--export <file>]
            Exit: 0 passed, 1 check failed, 2 invalid arguments.
            """;

    private AdminCli() {}

    public static void main(String[] args) {
        System.exit(run(args, System.getenv(), System.out, System.err));
    }

    static int run(String[] args, Map<String, String> environment, PrintStream out, PrintStream err) {
        if (args.length == 1 && args[0].equals("--version")) {
            out.println("OpenBullet Migration " + ApplicationInfo.buildVersion());
            return 0;
        }
        if (args.length == 1 && args[0].equals("--license")) {
            out.print(ApplicationInfo.license());
            return 0;
        }
        if (args.length == 1 && (args[0].equals("--help") || args[0].equals("-h"))) {
            out.print(HELP);
            return 0;
        }
        String command = args.length == 0 ? "" : args[0];
        Path target = null;
        boolean exportable = switch (command) {
            case "changelog" -> (args.length == 6 || args.length == 8) && args[1].equals("--between");
            case "report", "diagnose", "integrity" -> args.length >= 3;
            default -> false;
        };
        if (exportable && args[args.length - 2].equals("--export")) {
            try {
                String destination = args[args.length - 1];
                if (destination.startsWith("file:///")) {
                    var uri = java.net.URI.create(destination);
                    if (uri.getPath().startsWith("//")) throw new IllegalArgumentException("Expected a local file");
                    target = Path.of(uri);
                } else {
                    target = Path.of(destination);
                }
                ReportDocument.Format.of(target);
            } catch (IllegalArgumentException invalid) {
                err.println("Choose a new .md, .html or .pdf file.");
                return 2;
            }
            args = java.util.Arrays.copyOf(args, args.length - 2);
        }
        if (command.equals("changelog")) return changelog(args, target, out, err);
        boolean usage = switch (command) {
            case "config" -> args.length != 3;
            case "diagnose" -> args.length != 4;
            case "report" -> args.length != 4 && !((args.length == 6 || args.length == 8)
                    && args[4].equals("--history") && (args.length == 6
                    || args[6].equals("--keep") && args[7].matches("[1-9][0-9]{0,8}")));
            case "history", "verify-history" -> args.length != 2;
            case "compare" -> args.length != 3;
            case "integrity" -> args.length != 3;
            default -> true;
        };
        boolean needsHost = command.equals("config") || command.equals("diagnose") || command.equals("report");
        if (usage || needsHost && !args[1].equals("native") && !args[1].equals("web")) {
            err.print(HELP);
            return 2;
        }
        for (String arg : args) {
            if (arg.isBlank()) {
                err.print(HELP);
                return 2;
            }
        }

        try {
            if (command.equals("report")) return summary(args, environment, target, out, err);
            var result = switch (command) {
                case "history" -> ReportHistory.list(Path.of(args[1]));
                case "verify-history" -> ReportHistory.verify(Path.of(args[1]));
                case "compare" -> ReportHistory.compare(Path.of(args[1]), Path.of(args[2]));
                default -> null;
            };
            if (result != null) {
                out.println(result);
                return result.get("valid").getAsBoolean() && !out.checkError() ? 0 : 1;
            }
        } catch (IOException | RuntimeException failure) {
            if (command.equals("verify-history")) out.println(ReportHistory.verification(0, false));
            err.println("Check failed: REPORT_ERROR");
            return 1;
        }

        var json = new JsonObject();
        json.addProperty("command", command);
        try {
            CoreIntegrityRepository.Report report = null;
            if (command.equals("integrity")) {
                var file = Path.of(args[1]);
                var reference = Path.of(args[2]);
                checkFiles(file, reference);
                report = new CoreIntegrityRepository(new SqliteDatabase(file))
                        .inspectFull(DatabaseBackup.inspectSchema(reference));
                json.addProperty("integrityCheck", "ok");
            } else {
                var host = args[1].equals("native") ? Host.NATIVE : Host.WEB;
                var base = Path.of(args[2]);
                if (!Files.isDirectory(base)) throw new IOException();
                var prepared = ApplicationBootstrap.prepare(host, base, environment, err::println);
                json.addProperty("host", host.name());
                if (command.equals("diagnose")) {
                    var reference = Path.of(args[3]);
                    checkFiles(prepared.database(), reference);
                    var started = prepared.start(DatabaseBackup.inspectSchema(reference));
                    report = started.initial().administration().integrity();
                }
            }
            if (report != null) counts(json, report);
            boolean valid = report == null || report.valid();
            json.addProperty("valid", valid);
            return emit(json, target, out, err);
        } catch (IOException | SQLException | RuntimeException failure) {
            String code = errorCode(failure);
            err.println("Check failed: " + code);
            if (target != null) {
                String name = command.equals("integrity") ? "Database integrity" : "Application diagnostics";
                saveReport(new CheckReport(name).add(name, "failed (" + code + ")", null), target, err);
            }
            return 1;
        }
    }

    private static int changelog(String[] args, Path target, PrintStream out, PrintStream err) {
        boolean range = args.length >= 2 && args[1].equals("--between");
        int option = range ? 4 : 1;
        boolean list = args.length == option + 1 && args[option].equals("--list");
        boolean search = args.length == option + 2 && args[option].equals("--search") && !args[option + 1].isBlank();
        String format = "[0-9]+[.][0-9]+[.][0-9]+";
        boolean version = !range && args.length == 2 && args[1].matches(format);
        if ((range && (args.length < 4 || !args[2].matches(format) || !args[3].matches(format)))
                || (args.length != option && !list && !version && !search)) {
            err.print(HELP);
            return 2;
        }
        try {
            var notes = ReleaseNotes.bundled();
            if (args.length == 1) out.print(notes.markdown());
            else {
                var entries = range ? notes.between(args[2], args[3]) : notes.releases();
                if (range && entries.isEmpty()) {
                    err.println("No changes between identical releases.");
                    return target == null ? 0 : 1;
                }
                if (search) entries = ReleaseNotes.search(entries, args[option + 1]);
                if (version) {
                    String selected = args[1];
                    entries = entries.stream().filter(r -> r.version().equals(selected)).toList();
                }
                if (entries.isEmpty()) {
                    err.println("No matching release.");
                    return 1;
                }
                if (target != null) {
                    try {
                        new ReleaseExport(args[2], args[3], entries).save(target);
                        return 0;
                    } catch (java.nio.file.FileAlreadyExistsException exists) {
                        err.println("Export file already exists.");
                        return 1;
                    } catch (IOException | SecurityException failure) {
                        err.println("Cannot save release comparison.");
                        return 1;
                    }
                }
                if (list || search) entries.forEach(entry -> out.println(entry.title()));
                else out.println(ReleaseNotes.markdown(entries));
            }
            return out.checkError() ? 1 : 0;
        } catch (java.util.NoSuchElementException unknown) {
            err.println("Unknown release. See changelog --list.");
            return 1;
        } catch (IllegalArgumentException reversed) {
            err.println("Starting release must not be newer than the destination.");
            return 2;
        } catch (IllegalStateException | java.io.UncheckedIOException | java.time.DateTimeException failure) {
            err.println("Cannot read bundled release notes.");
            return 1;
        }
    }

    private static int summary(String[] args, Map<String, String> environment, Path target, PrintStream out, PrintStream err) throws IOException {
        var host = args[1].equals("native") ? Host.NATIVE : Host.WEB;
        var json = new JsonObject();
        json.addProperty("command", "report");
        json.addProperty("host", host.name());
        var config = stage(json, "config");
        var diagnose = stage(json, "diagnose");
        var integrity = stage(json, "integrity");

        try {
            var base = Path.of(args[2]);
            if (!Files.isDirectory(base)) throw new IOException();
            var prepared = ApplicationBootstrap.prepare(host, base, environment, err::println);
            config.addProperty("status", "passed");

            var reference = Path.of(args[3]);
            checkFiles(prepared.database(), reference);
            var schema = DatabaseBackup.inspectSchema(reference);
            // Settings failures do not prevent an independent SQLite check.
            check(diagnose, () -> prepared.start(schema).initial().administration().integrity());
            check(integrity, () -> new CoreIntegrityRepository(new SqliteDatabase(prepared.database()))
                    .inspectFull(schema));
        } catch (IOException | SQLException | RuntimeException failure) {
            if (passed(config)) {
                failed(diagnose, failure);
                failed(integrity, failure);
            } else {
                failed(config, failure);
            }
        }
        boolean valid = passed(config) && passed(diagnose) && passed(integrity);
        json.addProperty("valid", valid);
        if (args.length >= 6) {
            int keep = args.length == 8 ? Integer.parseInt(args[7]) : Integer.MAX_VALUE;
            ReportHistory.append(Path.of(args[5]), json, keep);
        }
        return emit(json, target, out, err);
    }

    private static int emit(JsonObject json, Path target, PrintStream out, PrintStream err) {
        out.println(json);
        boolean valid = json.get("valid").getAsBoolean();
        if (target != null) {
            String title = json.has("host") ? "Application diagnostics | " + json.get("host").getAsString()
                    : "Database integrity";
            var report = new CheckReport(title);
            if (json.has("config")) {
                report.add(title, valid ? "passed" : "failed", null);
                addStage(report, "Configuration", json.getAsJsonObject("config"));
                addStage(report, "Application diagnostics", json.getAsJsonObject("diagnose"));
                addStage(report, "Database integrity", json.getAsJsonObject("integrity"));
            } else {
                addStage(report, title, json);
            }
            if (!saveReport(report, target, err)) return 1;
        }
        return valid && !out.checkError() ? 0 : 1;
    }

    private static boolean saveReport(CheckReport report, Path target, PrintStream err) {
        try {
            report.document().save(target);
            return true;
        } catch (IOException | SecurityException failure) {
            err.println("Cannot save report. Choose a new writable file.");
            return false;
        }
    }

    private static void addStage(CheckReport report, String name, JsonObject result) {
        String status = result.has("status") ? result.get("status").getAsString()
                : result.get("valid").getAsBoolean() ? "passed" : "failed";
        if (result.has("error")) status += " (" + result.get("error").getAsString() + ")";
        var counts = result.has("tablesChecked") ? new CheckReport.Counts(
                result.get("tablesChecked").getAsInt(), result.get("invalidIds").getAsLong(),
                result.get("foreignKeyViolations").getAsLong()) : null;
        report.add(name, status, counts);
    }

    private static JsonObject stage(JsonObject json, String name) {
        var result = new JsonObject();
        result.addProperty("status", "skipped");
        json.add(name, result);
        return result;
    }

    private static boolean passed(JsonObject result) {
        return result.get("status").getAsString().equals("passed");
    }

    @FunctionalInterface
    private interface Check {
        CoreIntegrityRepository.Report run() throws IOException, SQLException;
    }

    private static void check(JsonObject stage, Check check) {
        try {
            var report = check.run();
            counts(stage, report);
            stage.addProperty("status", report.valid() ? "passed" : "failed");
        } catch (IOException | SQLException | RuntimeException failure) {
            failed(stage, failure);
        }
    }

    private static void counts(JsonObject json, CoreIntegrityRepository.Report report) {
        json.addProperty("tablesChecked", report.tablesChecked());
        json.addProperty("invalidIds", report.invalidIds());
        json.addProperty("foreignKeyViolations", report.foreignKeyViolations());
    }

    private static void failed(JsonObject stage, Exception failure) {
        stage.addProperty("status", "failed");
        stage.addProperty("error", errorCode(failure));
    }

    private static String errorCode(Exception failure) {
        return switch (failure) {
            case SQLException sql -> "DATABASE_" + SqliteDatabase.classify(sql);
            case IOException ignored -> "FILE_ERROR";
            case IllegalArgumentException ignored -> "INVALID_INPUT";
            default -> "UNEXPECTED";
        };
    }

    private static void checkFiles(Path file, Path reference) throws IOException {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || !Files.isRegularFile(reference, NOFOLLOW_LINKS)
                || Files.isSameFile(file, reference)) throw new IOException();
    }
}
