package org.openbullet.migration;

import com.google.gson.JsonObject;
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
              config <native|web> <base-directory>
              diagnose <native|web> <base-directory> <trusted-reference.db>
              integrity <database.db> <trusted-reference.db>
            Exit: 0 passed, 1 check failed, 2 invalid arguments.
            """;

    private AdminCli() {}

    public static void main(String[] args) {
        System.exit(run(args, System.getenv(), System.out, System.err));
    }

    static int run(String[] args, Map<String, String> environment, PrintStream out, PrintStream err) {
        if (args.length == 1 && (args[0].equals("--help") || args[0].equals("-h"))) {
            out.print(HELP);
            return 0;
        }
        String command = args.length == 0 ? "" : args[0];
        boolean usage = switch (command) {
            case "config" -> args.length != 3;
            case "diagnose" -> args.length != 4;
            case "integrity" -> args.length != 3;
            default -> true;
        };
        if (usage || !command.equals("integrity") && !args[1].equals("native") && !args[1].equals("web")) {
            err.print(HELP);
            return 2;
        }
        for (String arg : args) {
            if (arg.isBlank()) {
                err.print(HELP);
                return 2;
            }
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
            if (report != null) {
                json.addProperty("tablesChecked", report.tablesChecked());
                json.addProperty("invalidIds", report.invalidIds());
                json.addProperty("foreignKeyViolations", report.foreignKeyViolations());
            }
            boolean valid = report == null || report.valid();
            json.addProperty("valid", valid);
            out.println(json);
            return valid && !out.checkError() ? 0 : 1;
        } catch (IOException | SQLException | RuntimeException failure) {
            String code = switch (failure) {
                case SQLException sql -> "DATABASE_" + SqliteDatabase.classify(sql);
                case IOException ignored -> "FILE_ERROR";
                case IllegalArgumentException ignored -> "INVALID_INPUT";
                default -> "UNEXPECTED";
            };
            err.println("Check failed: " + code);
            return 1;
        }
    }

    private static void checkFiles(Path file, Path reference) throws IOException {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || !Files.isRegularFile(reference, NOFOLLOW_LINKS)
                || Files.isSameFile(file, reference)) throw new IOException();
    }
}
