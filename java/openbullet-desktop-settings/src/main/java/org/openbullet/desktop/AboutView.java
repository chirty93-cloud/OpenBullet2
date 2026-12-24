package org.openbullet.desktop;

import javafx.scene.control.*;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import org.openbullet.info.ApplicationInfo;

import java.util.ResourceBundle;
import java.util.function.Consumer;

/** Local version and license view. Only explicit clicks leave the application. */
final class AboutView {
    final VBox page;

    AboutView(ResourceBundle texts, DesktopErrors errors, Consumer<String> open) {
        var title = new Label("OpenBullet Desktop");
        title.getStyleClass().add("title");
        var description = new Label(texts.getString("aboutScope"));
        description.setWrapText(true);
        var version = new Label(texts.getString("aboutVersion").formatted(
                System.getProperty("jpackage.app-version", "JAR"), ApplicationInfo.buildVersion(), Runtime.version()));
        version.setId("aboutVersion");
        version.setWrapText(true);
        version.getStyleClass().add("hint");
        var credits = new Label(texts.getString("aboutCredits") + "  " + String.join(", ", ApplicationInfo.contributors()));
        credits.setWrapText(true);
        var links = new FlowPane(12, 6);
        for (String id : new String[]{"aboutRepository", "aboutIssues"}) {
            var link = new Hyperlink(texts.getString(id));
            link.setId(id);
            String url = "https://github.com/chirty93-cloud/OpenBullet2" + (id.equals("aboutIssues") ? "/issues" : "");
            link.setOnAction(event -> errors.guard(() -> open.accept(url)));
            links.getChildren().add(link);
        }
        var card = new VBox(10, title, description, version, credits, links);
        card.getStyleClass().add("card");
        var heading = new Label(texts.getString("aboutLicense"));
        heading.getStyleClass().add("heading");
        var license = new TextArea(ApplicationInfo.license());
        license.setId("projectLicense");
        license.setEditable(false);
        license.setWrapText(true);
        license.setPrefRowCount(15);
        heading.setLabelFor(license);
        page = new VBox(14, card, heading, license);
    }
}
