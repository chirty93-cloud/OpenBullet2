package org.openbullet.desktop;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import org.openbullet.database.SqliteDatabase;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.sql.SQLException;
import java.util.ResourceBundle;

/** Only known, localized messages reach the shell. Never display raw paths, SQL or exception messages. */
final class DesktopErrors {
    private final ResourceBundle messages;
    private final Label label = new Label();
    final HBox banner;

    DesktopErrors(ResourceBundle messages) {
        this.messages = messages;
        label.setId("appError");
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(label, Priority.ALWAYS);
        var dismiss = new Button(messages.getString("dismiss"));
        dismiss.setId("dismissError");
        dismiss.setOnAction(e -> clear());
        banner = new HBox(12, label, dismiss);
        banner.setAlignment(Pos.CENTER_LEFT);
        banner.getStyleClass().add("error-banner");
        banner.managedProperty().bind(banner.visibleProperty());
        clear();
    }

    void clear() {
        label.setText("");
        banner.setVisible(false);
    }

    void guard(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            report(failure);
        }
    }

    void report(Throwable failure) {
        String key = switch (failure) {
            case AccessDeniedException ignored -> "accessError";
            case SecurityException ignored -> "accessError";
            case NoSuchFileException ignored -> "missingError";
            case IOException ignored -> "ioError";
            case SQLException sql -> switch (SqliteDatabase.classify(sql)) {
                case BUSY, LOCKED -> "busyError";
                default -> "databaseError";
            };
            case IllegalArgumentException ignored -> "inputError";
            default -> "unexpectedError";
        };
        message(key);
    }

    void message(String key) {
        label.setText(messages.getString(key));
        banner.setVisible(true);
    }
}
