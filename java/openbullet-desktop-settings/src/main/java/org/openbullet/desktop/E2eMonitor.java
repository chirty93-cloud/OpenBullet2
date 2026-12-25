package org.openbullet.desktop;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import javafx.concurrent.Task;
import org.openbullet.reporting.ReportDocument;
import java.io.UncheckedIOException;
import javafx.scene.control.*;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.Set;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Follows one local CoreE2E JSONL stream. No executable or command comes from the log. */
final class E2eMonitor extends TitledPane {
    private final ResourceBundle texts;
    private final Label status = new Label(), counts = new Label();
    private final ListView<String> timeline = new ListView<>();
    private final Button stop = new Button();
    private Task<Snapshot> active;

    private final Button start = new Button(), abort = new Button(), open = new Button();
    private final ComboBox<String> history = new ComboBox<>();
    private final Label archive = new Label();
    private final E2ePerformance performance;
    private final Path root, suite;
    final E2eSchedule schedule;
    private final Label resources = new Label(), comparison = new Label();
    private E2eRun owned;
    private Runnable close;

    E2eMonitor(ResourceBundle texts, Path root) {
        this(texts, root, E2eRun.configuredSuite());
    }

    E2eMonitor(ResourceBundle texts, Path archiveRoot, Path suite) {
        this.root = archiveRoot.normalize();
        this.suite = suite;
        performance = new E2ePerformance(texts);
        this.texts = texts;
        setId("e2ePanel");
        setText(text("e2eTitle"));
        setAnimated(false);
        setExpanded(false);
        open.setText(text("e2eOpen"));
        start.setText(text("e2eStart"));
        start.setId("e2eStart");
        start.setDisable(suite == null);
        start.setOnAction(_ -> launch());
        abort.setId("e2eAbort");
        abort.setText(text("e2eAbort"));
        abort.setDisable(true);
        abort.setOnAction(_ -> cancelRun());
        history.setId("e2eHistory");
        history.setPromptText(text("e2eHistory"));
        history.setPrefWidth(310);
        history.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String name) {
                if (name == null) return "";
                return name.substring(0, 4) + "-" + name.substring(4, 6) + "-" + name.substring(6, 8)
                        + "  " + name.substring(9, 11) + ":" + name.substring(11, 13) + ":"
                        + name.substring(13, 15) + "." + name.substring(16, 19) + " UTC";
            }
            @Override public String fromString(String value) { throw new UnsupportedOperationException(); }
        });
        history.valueProperty().addListener((_, _, _) -> {
            String name = history.getValue();
            if (name != null && !running()) {
                Path dir = root.resolve(name);
                if (Files.isDirectory(root, NOFOLLOW_LINKS) && Files.isDirectory(dir, NOFOLLOW_LINKS)) {
                    follow(dir.resolve("events.jsonl"));
                    archive.setText(dir.toString());
                }
            }
        });
        expandedProperty().addListener((_, _, expanded) -> {
            if (expanded && !running()) refreshHistory();
        });
        archive.setWrapText(true);
        archive.setId("e2eArchive");
        open.setOnAction(_ -> {
            var dialog = new FileChooser();
            dialog.setTitle(getText());
            dialog.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSONL", "*.jsonl"));
            var file = dialog.showOpenDialog(getScene().getWindow());
            if (file != null) {
                history.setValue(null);
                follow(file.toPath());
            }
        });
        stop.setText(text("e2eStop"));
        stop.setId("e2eStop");
        stop.setDisable(true);
        stop.setOnAction(_ -> stop());
        status.setId("e2eStatus");
        status.setWrapText(true);
        counts.setId("e2eCounts");
        counts.setWrapText(true);
        var help = new Label(text("e2eHelp"));
        help.setWrapText(true);
        timeline.setId("e2eTimeline");
        timeline.setPrefHeight(210);
        timeline.setPlaceholder(new Label(text("e2eEmpty")));
        var setup = new Label(text("e2eSetup"));
        setup.setWrapText(true);
        setup.setVisible(suite == null);
        setup.setManaged(suite == null);
        schedule = new E2eSchedule(texts, () -> running() || active != null || close != null,
                this::launch, suite != null);
        resources.setId("e2eResources");
        comparison.setId("e2eComparison");
        for (var label : List.of(resources, comparison)) {
            label.setWrapText(true);
            label.managedProperty().bind(label.textProperty().isNotEmpty());
        }
        setContent(new VBox(10, new FlowPane(8, 8, start, abort, history), schedule, setup, archive, help,
                new FlowPane(8, 8, open, stop), status, counts, resources, comparison, performance, timeline));
    }

    private String text(String key) { return texts.getString(key); }

    void stop() {
        if (active == null) return;
        active.cancel();
        active = null;
        stop.setDisable(true);
        status.setText(text("e2eStopped"));
    }

    private record Snapshot(List<String> lines, int core, int java, int observer, String state, List<E2ePerformance.Sample> samples, String usage, String comparison) {}

    private final class Stream {
        final List<String> lines = new ArrayList<>();
        final List<E2ePerformance.Sample> samples = new ArrayList<>();
        int core, java, observer;
        boolean isolated, cleaned, mismatch;
        String terminal;
        String usage = "", analysis = "";

        long metric(JsonObject event, String key) throws IOException {
            if (!event.has(key) || event.get(key).isJsonNull()) return -1;
            long value = event.get(key).getAsLong();
            if (value < 0 || value > 1_000_000_000_000L) throw new IOException();
            return value;
        }

        Snapshot snapshot() {
            return new Snapshot(List.copyOf(lines), core, java, observer,
                    terminal == null ? "e2eLive" : terminal, List.copyOf(samples), usage, analysis);
        }

        void read(String line) throws IOException {
            if (terminal != null || lines.size() >= 1000) throw new IOException();
            JsonObject event;
            try (var reader = new JsonReader(new StringReader(line))) {
                reader.setStrictness(Strictness.STRICT);
                event = JsonParser.parseReader(reader).getAsJsonObject();
                if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException();
            }
            String side = event.get("side").getAsString();
            String phase = event.get("phase").getAsString();
            if (!phase.matches("[a-z][a-z0-9-]{0,47}")) throw new IOException();
            String label = switch (side) {
                case "core" -> { core++; yield "C#"; }
                case "java" -> { java++; yield "Java"; }
                case "observer" -> { observer++; yield text("e2eObserver"); }
                default -> throw new IOException();
            };
            String detail = "";
            if (event.has("rssKiB")) {
                usage = text("e2eLiveUsage").formatted(phase, E2eComparison.cpuTime(metric(event, "cpuMs")),
                        E2eComparison.memory(metric(event, "rssKiB")));
                long percent = metric(event, "cpuPercent");
                if (percent >= 0) usage += " · CPU " + percent + "%";
                detail = usage;
            }
            if (event.has("started")) detail = text("e2eStarted");
            if (event.has("exit")) {
                int code = event.get("exit").getAsInt();
                boolean expected = event.has("expected") && event.get("expected").getAsInt() == code;
                long ms = event.get("ms").getAsLong();
                if (ms < 0 || ms > 86_400_000) throw new IOException();
                samples.add(new E2ePerformance.Sample(phase, ms, code, metric(event, "cpuMs"), metric(event, "peakKiB")));
                usage = text("e2eUsage").formatted(E2eComparison.cpuTime(E2eComparison.cpu(samples)),
                        E2eComparison.memory(E2eComparison.peak(samples)));
                mismatch |= !expected;
                detail = text(expected ? "e2eExpected" : "e2eUnexpected").formatted(code, event.get("ms").getAsLong());
            }
            if (event.has("valid")) detail = text(event.get("valid").getAsBoolean() ? "e2eValid" : "e2eRejected");
            if (side.equals("observer")) {
                switch (phase) {
                    case "sandbox" -> {
                        if (!lines.isEmpty()) throw new IOException();
                        isolated = event.has("isolated") && event.get("isolated").getAsBoolean()
                                && !event.get("ipSockets").getAsBoolean();
                        detail = text(isolated ? "e2eIsolated" : "e2eUnknown");
                    }
                    case "worker-cleanup" -> cleaned = event.get("cleaned").getAsBoolean();
                    case "complete" -> terminal = isolated && cleaned && !mismatch && core > 0 && java > 0
                            && event.get("cleaned").getAsBoolean() ? "e2eDone" : "e2eUnknown";
                    case "cancelled" -> terminal = "e2eCancelled";
                    case "failed" -> terminal = "e2eFailed";
                    default -> { }
                }
            }
            lines.add((lines.size() + 1) + " · " + label + " · " + phase + (detail.isEmpty() ? "" : " · " + detail));
        }
    }

    private String compare(Path directory, Stream current) {
        if (!"e2eDone".equals(current.terminal)) return text("e2eExcluded");
        try {
            for (var candidate : E2eRun.history(root)) {
                if (candidate.compareTo(directory) >= 0) continue;
                var previous = new Stream();
                var path = candidate.resolve("events.jsonl");
                try (var input = Files.newInputStream(path, NOFOLLOW_LINKS)) {
                    byte[] data = input.readNBytes(1048577);
                    if (data.length == 0 || data.length > 1048576 || data[data.length - 1] != 10) continue;
                    var lines = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString().lines().iterator();
                    while (lines.hasNext()) {
                        var line = lines.next();
                        if (line.length() > 2048) throw new IOException();
                        previous.read(line);
                    }
                } catch (IOException | RuntimeException invalid) {
                    continue;
                }
                if ("e2eDone".equals(previous.terminal)
                        && E2eComparison.compatible(current.samples, previous.samples))
                    return E2eComparison.describe(texts, candidate.getFileName().toString(), previous.samples, current.samples);
            }
            return text("e2eBaseline");
        } catch (IOException failure) {
            return text("e2eArchiveError");
        }
    }

    boolean running() { return owned != null; }

    void stopAndClose(Runnable action) {
        schedule.shutdown();
        close = action;
        cancelRun();
    }

    private void cancelRun() {
        if (!running() || abort.isDisabled()) return;
        abort.setDisable(true);
        status.setText(text("e2eCancelling"));
        owned.cancel();
    }

    private void refreshHistory() {
        history.setValue(null);
        try {
            history.getItems().setAll(E2eRun.history(root).stream().map(p -> p.getFileName().toString()).toList());
        } catch (IOException error) {
            history.getItems().clear();
            archive.setText(text("e2eArchiveError"));
        }
    }

    private void launch() {
        if (running() || suite == null) return;
        stop();
        history.setValue(null);
        archive.setText("");
        var run = new E2eRun(suite);
        owned = run;
        start.setDisable(true);
        history.setDisable(true);
        open.setDisable(true);
        abort.setDisable(false);
        var stream = new Stream();
        display(stream.snapshot());
        var task = new Task<Path>() {
            @Override protected Path call() throws Exception {
                Path dir = run.execute(root, line -> {
                    try { stream.read(line); }
                    catch (IOException error) { throw new UncheckedIOException(error); }
                    var snapshot = stream.snapshot();
                    javafx.application.Platform.runLater(() -> {
                        if (owned == run) {
                            display(snapshot);
                            if (!snapshot.state().equals("e2eLive")) abort.setDisable(true);
                        }
                    });
                });
                stream.analysis = compare(dir, stream);
                var result = stream.snapshot();
                javafx.application.Platform.runLater(() -> {
                    if (owned == run) display(result);
                });
                var sections = new ArrayList<ReportDocument.Section>();
                sections.add(new ReportDocument.Section(text(result.state()), text("e2eCounts").formatted(
                        result.core(), result.java(), result.observer())));
                sections.add(new ReportDocument.Section(text("e2eCompare"), result.comparison() + "\n" + result.usage()));
                var stages = new StringBuilder();
                int index = 0;
                for (var sample : result.samples())
                    stages.append(++index).append(". ").append(sample.phase()).append(" · ")
                            .append(sample.millis()).append(" ms · CPU ").append(E2eComparison.cpuTime(sample.cpu()))
                            .append(" · RSS ").append(E2eComparison.memory(sample.peak())).append("\n");
                if (!stages.isEmpty()) sections.add(new ReportDocument.Section(text("e2eDuration"), stages.toString()));
                sections.add(new ReportDocument.Section(text("e2eTitle"), String.join("\n", result.lines())));
                var report = new ReportDocument(text("e2eTitle") + " · " + dir.getFileName(), sections,
                        E2ePerformance.charts(texts, result.samples()));
                for (var suffix : List.of(".md", ".html", ".pdf")) report.save(dir.resolve("report" + suffix));
                return dir;
            }
        };
        task.setOnSucceeded(_ -> finished(text("e2eSaved") + " " + task.getValue()));
        task.setOnFailed(_ -> {
            status.setText(text("e2eError"));
            finished(text("e2eArchiveError"));
        });
        Thread.startVirtualThread(task);
    }

    private void finished(String message) {
        owned = null;
        start.setDisable(false);
        abort.setDisable(true);
        history.setDisable(false);
        open.setDisable(false);
        archive.setText(message);
        refreshHistory();
        if (close != null) close.run();
    }

    private List<E2ePerformance.Sample> shown = List.of();

    private void display(Snapshot value) {
        timeline.getItems().setAll(value.lines());
        if (!value.lines().isEmpty()) timeline.scrollTo(value.lines().size() - 1);
        counts.setText(text("e2eCounts").formatted(value.core(), value.java(), value.observer()));
        status.setText(text(value.state()));
        resources.setText(value.usage());
        comparison.setText(value.comparison());
        if (!shown.equals(value.samples())) {
            shown = value.samples();
            performance.show(shown);
        }
    }

    void follow(Path path) {
        if (running()) return;
        archive.setText("");
        shown = List.of();
        performance.show(shown);
        stop();
        timeline.getItems().clear();
        counts.setText("");
        resources.setText("");
        comparison.setText("");
        status.setText(text("e2eLive"));
        stop.setDisable(false);
        var task = new Task<Snapshot>() {
            @Override protected Snapshot call() throws Exception {
                if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) throw new IOException();
                var stream = new Stream();
                var buffer = ByteBuffer.allocate(4096);
                var line = ByteBuffer.allocate(2048);
                int idle = 0;
                try (var file = FileChannel.open(path, Set.of(StandardOpenOption.READ, NOFOLLOW_LINKS))) {
                    while (!isCancelled()) {
                        if (file.size() < file.position() || file.size() > 1048576) throw new IOException();
                        if (file.read(buffer.clear()) <= 0) {
                            if (++idle > 600) throw new IOException();
                            Thread.sleep(200);
                            continue;
                        }
                        idle = 0;
                        buffer.flip();
                        while (buffer.hasRemaining()) {
                            byte b = buffer.get();
                            if (b == '\n') {
                                stream.read(StandardCharsets.UTF_8.newDecoder().decode(line.flip()).toString());
                                line.clear();
                            } else line.put(b);
                        }
                        if (stream.terminal != null) {
                            if (line.position() != 0 || file.size() != file.position()) throw new IOException();
                            if (path.getParent() != null && root.equals(path.getParent().getParent()))
                                stream.analysis = compare(path.getParent(), stream);
                            return stream.snapshot();
                        }
                        updateValue(stream.snapshot());
                    }
                }
                return null;
            }
        };
        active = task;
        task.valueProperty().addListener((_, _, value) -> {
            if (active != task || value == null) return;
            display(value);
        });
        task.setOnSucceeded(_ -> finish(task, false));
        task.setOnFailed(_ -> finish(task, true));
        Thread.startVirtualThread(task);
    }

    private void finish(Task<Snapshot> task, boolean error) {
        if (active != task) return;
        active = null;
        stop.setDisable(true);
        if (error) status.setText(text("e2eError"));
    }
}
