package org.openbullet.desktop;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import javafx.concurrent.Task;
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

    E2eMonitor(ResourceBundle texts) {
        this.texts = texts;
        setId("e2ePanel");
        setText(text("e2eTitle"));
        setAnimated(false);
        setExpanded(false);
        var open = new Button(text("e2eOpen"));
        open.setOnAction(_ -> {
            var dialog = new FileChooser();
            dialog.setTitle(getText());
            dialog.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSONL", "*.jsonl"));
            var file = dialog.showOpenDialog(getScene().getWindow());
            if (file != null) follow(file.toPath());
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
        setContent(new VBox(10, help, new FlowPane(8, 8, open, stop), status, counts, timeline));
    }

    private String text(String key) { return texts.getString(key); }

    void stop() {
        if (active == null) return;
        active.cancel();
        active = null;
        stop.setDisable(true);
        status.setText(text("e2eStopped"));
    }

    private record Snapshot(List<String> lines, int core, int java, int observer, String state) {}

    private final class Stream {
        final List<String> lines = new ArrayList<>();
        int core, java, observer;
        boolean isolated, cleaned, mismatch;
        String terminal;

        Snapshot snapshot() {
            return new Snapshot(List.copyOf(lines), core, java, observer,
                    terminal == null ? "e2eLive" : terminal);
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
            if (event.has("started")) detail = text("e2eStarted");
            if (event.has("exit")) {
                int code = event.get("exit").getAsInt();
                boolean expected = event.has("expected") && event.get("expected").getAsInt() == code;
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
                    case "failed" -> terminal = "e2eFailed";
                    default -> { }
                }
            }
            lines.add((lines.size() + 1) + " · " + label + " · " + phase + (detail.isEmpty() ? "" : " · " + detail));
        }
    }

    void follow(Path path) {
        stop();
        timeline.getItems().clear();
        counts.setText("");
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
            timeline.getItems().setAll(value.lines());
            if (!value.lines().isEmpty()) timeline.scrollTo(value.lines().size() - 1);
            counts.setText(text("e2eCounts").formatted(value.core(), value.java(), value.observer()));
            status.setText(text(value.state()));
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
