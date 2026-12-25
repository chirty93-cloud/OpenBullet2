package org.openbullet.desktop;

import javafx.application.Platform;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ResourceBundle;
import java.util.function.BooleanSupplier;

/** Session only. A busy tick is skipped, never queued or replayed. */
final class E2eSchedule extends FlowPane {
    private final CheckBox enabled = new CheckBox();
    private final ComboBox<Integer> minutes = new ComboBox<>();
    private final Label next = new Label();
    private final BooleanSupplier busy;
    private final Runnable launch;
    private final ResourceBundle texts;
    private Thread timer;

    E2eSchedule(ResourceBundle texts, BooleanSupplier busy, Runnable launch, boolean available) {
        super(8, 8);
        this.texts = texts;
        this.busy = busy;
        this.launch = launch;
        enabled.setText(texts.getString("e2eSchedule"));
        enabled.setId("e2eSchedule");
        minutes.setId("e2eInterval");
        minutes.getItems().addAll(5, 15, 30, 60, 120, 240);
        minutes.setValue(30);
        minutes.disableProperty().bind(enabled.selectedProperty());
        enabled.selectedProperty().addListener((_, _, selected) -> {
            if (selected) arm(false);
            else {
                if (timer != null) timer.interrupt();
                timer = null;
                next.setText("");
            }
        });
        setDisable(!available);
        getChildren().addAll(enabled, minutes, new Label("min"), next);
    }

    private void arm(boolean skipped) {
        Duration delay = Duration.ofMinutes(minutes.getValue());
        String time = ZonedDateTime.now().plus(delay).format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        next.setText(texts.getString(skipped ? "e2eSkipped" : "e2eNext").formatted(time));
        timer = Thread.startVirtualThread(() -> {
            try {
                Thread.sleep(delay);
                var token = Thread.currentThread();
                Platform.runLater(() -> {
                    if (timer == token) tick();
                });
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        });
    }

    void tick() {
        if (!enabled.isSelected()) return;
        timer.interrupt();
        boolean skip = busy.getAsBoolean();
        arm(skip);
        if (!skip) launch.run();
    }

    void shutdown() { enabled.setSelected(false); }
}
