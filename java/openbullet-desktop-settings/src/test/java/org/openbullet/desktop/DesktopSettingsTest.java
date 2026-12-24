package org.openbullet.desktop;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.layout.FlowPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class DesktopSettingsTest {
    @TempDir Path root;

    @BeforeAll static void start() { Platform.startup(() -> Platform.setImplicitExit(false)); }
    @AfterAll static void stop() { Platform.exit(); }

    private interface Scenario { void run(DesktopSettings.View view) throws Exception; }

    private void show(Locale language, Scenario scenario) throws Exception {
        var task = new FutureTask<Void>(() -> {
            var view = new DesktopSettings.View(new Appearance(root), language);
            var stage = new Stage();
            try {
                stage.setScene(view.scene);
                stage.show();
                scenario.run(view);
            } finally {
                stage.close();
            }
            return null;
        });
        Platform.runLater(task);
        task.get(30, TimeUnit.SECONDS);
    }

    @Test void selectsPreviewsSavesAndReloads() throws Exception {
        Files.writeString(Files.createDirectory(root.resolve("Themes")).resolve("Ocean.css"),
                ":root { --surface-ground:#0b2941; --primary-color:#377ddc; }");
        show(Locale.forLanguageTag("pl"), view -> {
            var scene = view.scene;
            var save = (Button) scene.lookup("#save");
            assertEquals("Zapisz ustawienia", save.getText());
            assertTrue(save.isDisabled());
            assertEquals(18, ((FlowPane) scene.lookup("#colors")).getChildren().size());
            var themes = (ComboBox<?>) scene.lookup("#themes");
            themes.getSelectionModel().selectFirst();
            assertTrue(scene.lookup("#sample").getStyle().contains("#0B2941FF"));
            var wrap = (CheckBox) scene.lookup("#wrap");
            wrap.fire();
            save.fire();
            assertEquals("Ocean", new Appearance(root).load().theme());
            wrap.fire();
            scene.getAccelerators().get(new KeyCodeCombination(KeyCode.F5)).run();
            assertTrue(wrap.isSelected());
            assertTrue(save.isDisabled());
        });
    }

    @Test void enlargedTextAndKeyboardNavigation() throws Exception {
        Files.writeString(Files.createDirectory(root.resolve("Themes")).resolve("Sky.css"), "");
        show(Locale.ENGLISH, view -> {
            var scene = view.scene;
            scene.getRoot().setStyle("-fx-font-size: 19px;");
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            var reload = (Button) scene.lookup("#reload");
            reload.requestFocus();
            reload.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,
                    "", "", KeyCode.TAB, false, false, false, false));
            assertEquals(scene.lookup("#themes"), scene.getFocusOwner());
            assertTrue(((CheckBox) scene.lookup("#wrap")).isFocusTraversable());
            assertTrue(scene.lookup("#sample").getBoundsInParent().getWidth() > 0);
        });
    }

    @Test void recoversFromInvalidSettingsAfterReload() throws Exception {
        var document = Files.writeString(root.resolve("OpenBulletSettings.json"), "{");
        show(Locale.ENGLISH, view -> {
            assertTrue(view.scene.lookup("#wrap").isDisabled());
            Files.delete(document);
            var reload = (Button) view.scene.lookup("#reload");
            assertEquals("Reload", reload.getText());
            reload.fire();
            assertFalse(view.scene.lookup("#wrap").isDisabled());
            assertTrue(view.scene.lookup("#themes").isDisabled());
        });
    }
}
