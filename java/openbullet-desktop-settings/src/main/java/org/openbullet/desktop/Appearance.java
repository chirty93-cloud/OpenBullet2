package org.openbullet.desktop;

import com.google.gson.JsonObject;
import javafx.scene.paint.Color;
import org.openbullet.settings.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Local preview. Never pass user CSS, image URLs or raw strings to the JavaFX style engine. */
final class Appearance {
    private static final Pattern VARIABLE = Pattern.compile(
            "(?:^|[;{])\\s*--([a-zA-Z0-9-]+)\\s*:\\s*(#[0-9a-fA-F]{3,8})\\s*(?=;|})");
    private static final Map<String, String> ALIASES = Map.of(
            "primary-color", "PrimaryButton", "text-color", "ForegroundMain",
            "surface-ground", "BackgroundMain", "surface-card", "BackgroundSecondary",
            "surface-border", "BackgroundInput", "primary-color-text", "ForegroundButton");

    private final UserDataDirectoryProvider paths;
    private final UiSettingsReader reader;
    private final OpenBulletSettingsService service;

    Appearance(Path directory) {
        paths = new UserDataDirectoryProvider(directory, new UserDataSettingsOptions("."));
        reader = new UiSettingsReader(paths);
        service = new OpenBulletSettingsService(paths);
    }

    OpenBulletSettingsService service() { return service; }

    UiSettings load() throws IOException { return reader.load(); }

    List<String> names() throws IOException {
        return Files.notExists(paths.getPath("Themes"), NOFOLLOW_LINKS) ? List.of() : service.themes().names();
    }

    ThemeStore.Selection selection(UiSettings ui) throws IOException { return reader.themeSelection(ui); }

    void save(UiSettings previous, String theme, boolean wrap) throws IOException {
        if (!previous.desktop().equals(load().desktop())) throw new IOException("Appearance changed");
        var patch = new JsonObject();
        if (!previous.theme().equals(theme)) {
            if (!names().contains(theme)) throw new IOException("Theme unavailable");
            patch.addProperty("theme", theme);
        }
        patch.addProperty("wordWrap", wrap);
        service.updateAppearance(patch.toString());
    }

    record Palette(Map<String, String> colors, int overrides, List<String> invalid) {}

    Palette palette(UiSettings ui, String selected) throws IOException {
        String css = selected == null ? "" : new String(service.themes().read(selected),
                java.nio.charset.StandardCharsets.UTF_8);
        var colors = new TreeMap<String, String>();
        var invalid = new ArrayList<String>();
        var defaults = SettingsMigration.prepare("{\"GeneralSettings\":{}}").uiSettings().desktop().colors();
        ui.desktop().colors().forEach((key, raw) -> {
            try {
                colors.put(key, color(raw));
            } catch (IllegalArgumentException ex) {
                invalid.add(key);
                colors.put(key, color(defaults.get(key)));
            }
        });
        var overrides = new TreeMap<String, String>();
        var variables = VARIABLE.matcher(css.replaceAll("(?s)/\\*.*?\\*/", ""));
        while (variables.find()) {
            String name = variables.group(1);
            String key = ALIASES.getOrDefault(name, name.replace("-", ""));
            for (String field : colors.keySet()) {
                if (field.equalsIgnoreCase(key) && variables.group(2).matches("#(?:[a-fA-F0-9]{3}|[a-fA-F0-9]{6})")) {
                    overrides.put(field, color(variables.group(2)));
                }
            }
        }
        colors.putAll(overrides);
        return new Palette(Map.copyOf(colors), overrides.size(), List.copyOf(invalid));
    }

    private static String color(String value) {
        // WPF uses alpha first, JavaFX uses alpha last.
        if (value.matches("#[0-9A-Fa-f]{8}")) value = "#" + value.substring(3) + value.substring(1, 3);
        if (value.matches("#[0-9A-Fa-f]{4}")) value = "#" + value.substring(2) + value.charAt(1);
        return "#" + Color.web(value).toString().substring(2).toUpperCase(Locale.ROOT);
    }
}
