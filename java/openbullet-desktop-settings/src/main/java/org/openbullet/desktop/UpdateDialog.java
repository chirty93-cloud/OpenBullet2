package org.openbullet.desktop;

import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.TimeUnit;
import static org.openbullet.desktop.DesktopInstaller.*;

final class UpdateDialog {
    private final Stage owner;
    private final ResourceBundle texts;

    UpdateDialog(Stage owner, ResourceBundle texts) {
        this.owner = owner;
        this.texts = texts;
    }

    private String text(String key) { return texts.getString(key); }

    private boolean confirm(String key, String version) {
        var alert = new Alert(Alert.AlertType.CONFIRMATION, text(key).formatted(version),
                ButtonType.CANCEL, ButtonType.OK);
        if (owner.isShowing()) alert.initOwner(owner);
        alert.setHeaderText(text("updateTitle"));
        alert.getDialogPane().lookupButton(ButtonType.OK).setId("confirmUpdate");
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void error(String key) {
        var alert = new Alert(Alert.AlertType.ERROR, text(key));
        if (owner.isShowing()) alert.initOwner(owner);
        alert.setHeaderText(text("updateTitle"));
        alert.showAndWait();
    }

    void download(String current, String next) {
        if (!Files.isRegularFile(KEY, LinkOption.NOFOLLOW_LINKS)) {
            error("updateKey");
            return;
        }
        var task = new Task<Path>() {
            @Override protected Path call() throws Exception {
                if (!Files.isSameFile(image(), runningImage()) || Files.exists(PENDING))
                    throw new IOException("Unexpected installation");
                var session = Files.createTempDirectory(ROOT, "run-");
                boolean ready = false;
                try {
                    for (int i = 0; i < 2; i++) {
                        int index = i;
                        String version = i == 0 ? current : next;
                        updateMessage(text("updateDownloading").formatted(version));
                        UpdatePackages.download(session, version, fraction -> {
                            if (isCancelled()) throw new java.util.concurrent.CancellationException();
                            updateProgress(fraction < 0 ? -1 : index + fraction, 2);
                        });
                    }
                    updateMessage(text("updateVerifying"));
                    var plan = Plan.verified(session, current, next);
                    UpdateStorage.requireSpace(session, UpdateStorage.size(image()));
                    copyImage(image(), session.resolve("image"));
                    new NativeMachine(session, session.resolve("image"), plan).check(current);
                    Files.writeString(session.resolve("plan"), plan.encode(), StandardOpenOption.CREATE_NEW);
                    ready = !isCancelled();
                    return session;
                } finally {
                    if (!ready) cleanup(session);
                }
            }
        };
        var dialog = new Dialog<Void>();
        dialog.initOwner(owner);
        dialog.setTitle(text("updateTitle"));
        var pane = dialog.getDialogPane();
        pane.getButtonTypes().add(ButtonType.CANCEL);
        var bar = new ProgressBar();
        bar.setId("updateProgress");
        bar.setPrefWidth(390);
        bar.progressProperty().bind(task.progressProperty());
        var status = new Label();
        status.textProperty().bind(task.messageProperty());
        pane.setContent(new VBox(12, status, bar));
        dialog.setOnCloseRequest(event -> { if (!task.isDone()) task.cancel(); });
        task.setOnFailed(event -> {
            dialog.close();
            error(task.getException() instanceof FileSystemException ? "storageError" : "updateFailed");
        });
        task.setOnSucceeded(event -> {
            dialog.close();
            var session = task.getValue();
            if (confirm("updateConfirm", next)) handoff(session, Mode.APPLY);
            else Thread.startVirtualThread(() -> {
                try { cleanup(session); } catch (IOException ignored) { /* No installation started. */ }
            });
        });
        dialog.show();
        Thread.startVirtualThread(task);
    }

    void handoff(Path session, Mode mode) {
        try {
            var exe = launcher(session.resolve("image"));
            new ProcessBuilder(exe.toString(), switch (mode) {
                case APPLY -> "--apply-update";
                case REVERT -> "--revert-update";
                case RECOVER -> "--restore-update";
            },
                    Long.toString(ProcessHandle.current().pid())).directory(session.toFile()).start();
            Platform.exit();
        } catch (IOException failed) {
            error("updateFailed");
        }
    }

    /** Dispatch before loading any user profile, including when started from the rescue copy. */
    boolean start(List<String> args) {
        if (System.getProperty("jpackage.app-path") == null) return false;
        var image = runningImage();
        var session = image.getParent();
        boolean helper = ROOT.equals(session.getParent()) && session.getFileName().toString().startsWith("run-")
                && image.equals(session.resolve("image"));
        if (!helper && !Files.exists(PENDING)) {
            Thread.startVirtualThread(() -> {
                try { new UpdateStorage(ROOT).maintain(System.getProperty("jpackage.app-version")); }
                catch (Exception failure) {
                    System.getLogger("desktop").log(System.Logger.Level.WARNING, "Rescue maintenance deferred");
                }
            });
            return false;
        }
        try {
            if (!helper) {
                String id = Files.readAllLines(PENDING).getFirst();
                if (!id.matches("run-[0-9]+")) throw new IOException("Invalid recovery path");
                session = ROOT.resolve(id);
            }
            var plan = Plan.read(session);
            boolean apply = helper && args.size() == 2 && args.getFirst().equals("--apply-update");
            boolean restore = helper && args.size() == 2 && args.getFirst().equals("--restore-update");
            boolean revert = helper && args.size() == 2 && args.getFirst().equals("--revert-update");
            if (!apply && !restore && !revert && (!Files.exists(PENDING) || !confirm("updateRecover", plan.previous()))) {
                Platform.exit();
                return true;
            }
            if (helper) run(session, plan, apply ? Mode.APPLY : revert ? Mode.REVERT : Mode.RECOVER,
                    apply || restore || revert ? Long.parseLong(args.getLast()) : 0);
            else handoff(session, Mode.RECOVER);
        } catch (Exception failure) {
            error("updateRecoveryFailed");
            Platform.exit();
        }
        return true;
    }

    private void run(Path session, Plan plan, Mode mode, long parent) {
        var status = new Label(text(mode == Mode.APPLY ? "updateInstalling" : "updateRestoring"));
        status.setWrapText(true);
        var box = new VBox(16, status, new ProgressBar());
        box.setStyle("-fx-padding: 24;");
        owner.setScene(new Scene(box, 460, 190));
        owner.setTitle(text("updateTitle"));
        owner.setOnCloseRequest(e -> e.consume());
        owner.show();
        var task = new Task<Result>() {
            @Override protected Result call() throws Exception {
                var parentProcess = parent > 0 ? ProcessHandle.of(parent) : java.util.Optional.<ProcessHandle>empty();
                if (parent > 0 && parentProcess.isPresent())
                    parentProcess.get().onExit().get(60, TimeUnit.SECONDS);
                try (var channel = FileChannel.open(ROOT.resolve("update.lock"), StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE); var lock = channel.tryLock()) {
                    if (lock == null || Files.exists(ROOT.resolve("pending.json")))
                        throw new IOException("Update cannot proceed");
                    var archive = new UpdateArchive(ROOT);
                    Result result;
                    try {
                        try { archive.record(session, plan, UpdateArchive.Event.STARTED); }
                        catch (IOException ignored) { /* The recovery journal takes priority. */ }
                        if (!plan.equals(Plan.verified(session, plan.previous(), plan.next())))
                            throw new IOException("Update cannot proceed");
                        result = execute(PENDING, session.getFileName().toString(), plan,
                                new NativeMachine(session, image(), plan), mode);
                    } catch (Exception failure) {
                        try { archive.record(session, plan, UpdateArchive.Event.FAILED); }
                        catch (IOException logging) { failure.addSuppressed(logging); }
                        throw failure;
                    }
                    try {
                        Files.createFile(session.resolve("finished"));
                        archive.record(session, plan, result == Result.INSTALLED
                                ? UpdateArchive.Event.INSTALLED : UpdateArchive.Event.RESTORED);
                    } catch (IOException ignored) { /* Do not repeat installation on logging failure. */ }
                    return result;
                }
            }
        };
        task.setOnSucceeded(event -> finish(box, task.getValue() == Result.INSTALLED
                ? "updateInstalled" : "updateRestored"));
        task.setOnFailed(event -> finish(box, Files.exists(PENDING) ? "updateRecoveryFailed" : "updateFailed"));
        Thread.startVirtualThread(task);
    }

    private void finish(VBox box, String key) {
        owner.setOnCloseRequest(null);
        var message = new Label(text(key));
        message.setWrapText(true);
        var ok = new Button("OK");
        ok.setOnAction(event -> Platform.exit());
        box.getChildren().setAll(message, ok);
    }
}
