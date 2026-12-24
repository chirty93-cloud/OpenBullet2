package org.openbullet.desktop;

import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.*;

import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

/** One scene, one active view. Inactive forms retain drafts without retaining keyboard shortcuts. */
final class DesktopShell {
    record Page(String key, Region content, Runnable enter, Runnable leave, Runnable refresh, Runnable save) {}

    private final List<Page> pages = new ArrayList<>();
    private final VBox sidebar = new VBox(8);
    private final Label title = new Label();
    private final StackPane outlet = new StackPane();
    private final ScrollPane scroll;
    private final ResourceBundle messages;
    private Page active;
    final DesktopErrors errors;
    final Scene scene;

    DesktopShell(ResourceBundle messages) {
        this.messages = messages;
        errors = new DesktopErrors(messages);
        var brand = new Label("OpenBullet");
        brand.getStyleClass().add("brand");
        var mark = new Label("◈");
        mark.getStyleClass().add("brand-icon");
        var logo = new HBox(9, mark, brand);
        logo.setAlignment(Pos.CENTER_LEFT);
        sidebar.getChildren().add(logo);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(218);
        sidebar.setMinWidth(Region.USE_PREF_SIZE);
        title.getStyleClass().add("title");
        var space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        var reload = new Button(messages.getString("reload"));
        reload.setId("reload");
        reload.setOnAction(e -> {
            errors.clear();
            errors.guard(active.refresh());
        });
        var header = new HBox(14, title, space, reload);
        header.setAlignment(Pos.CENTER_LEFT);
        var toolbar = new VBox(12, header, errors.banner);
        toolbar.getStyleClass().add("toolbar");
        outlet.getStyleClass().add("page");
        scroll = new ScrollPane(outlet);
        scroll.setFitToWidth(true);
        scroll.setFocusTraversable(false);
        var content = new VBox(toolbar, scroll);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        var root = new BorderPane(content);
        var navigation = new ScrollPane(sidebar);
        navigation.setFitToWidth(true);
        navigation.setFitToHeight(true);
        navigation.setFocusTraversable(false);
        navigation.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        navigation.setPrefViewportWidth(218);
        root.setLeft(navigation);
        scene = new Scene(root, 1250, 770);
        scene.getStylesheets().add(DesktopShell.class.getResource("/desktop.css").toExternalForm());
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F5), reload::fire);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN),
                () -> errors.guard(active.save()));
    }

    void updateNotice(String version, Runnable open) {
        var link = new Hyperlink(messages.getString("updateAvailable") + " " + version);
        link.setWrapText(true);
        link.setOnAction(event -> errors.guard(open));
        sidebar.getChildren().add(link);
    }

    void updateUnavailable() {
        var notice = new Label(messages.getString("updateUnavailable"));
        notice.setWrapText(true);
        sidebar.getChildren().add(notice);
    }

    void group(String key) {
        var group = new Label(messages.getString(key));
        group.getStyleClass().add("group-title");
        sidebar.getChildren().add(group);
    }

    void register(Page page) {
        var link = new ToggleButton(messages.getString(page.key()));
        link.setId(page.key() + "Tab");
        link.setMaxWidth(Double.MAX_VALUE);
        link.setAlignment(Pos.CENTER_LEFT);
        link.setUserData(page);
        link.setOnAction(e -> show(page));
        sidebar.getChildren().add(link);
        pages.add(page);
        int index = pages.size();
        if (index <= 9) {
            link.setTooltip(new Tooltip("Alt+" + index));
            scene.getAccelerators().put(new KeyCodeCombination(KeyCode.valueOf("DIGIT" + index),
                    KeyCombination.ALT_DOWN), () -> show(page));
        }
        if (active == null) show(page);
    }

    void navigate(String key) {
        show(pages.stream().filter(page -> page.key().equals(key)).findFirst().orElseThrow());
    }

    private void show(Page next) {
        if (active != next) {
            errors.clear();
            if (active != null) errors.guard(active.leave());
            active = next;
            title.setText(messages.getString(next.key()));
            outlet.getChildren().setAll(next.content());
            scroll.setVvalue(0);
            scroll.setHvalue(0);
            errors.guard(next.enter());
        }
        for (var node : sidebar.getChildren()) {
            if (node instanceof ToggleButton link) link.setSelected(link.getUserData() == active);
        }
    }

    void close() {
        if (active != null) errors.guard(active.leave());
    }
}
