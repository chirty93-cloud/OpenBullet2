package org.openbullet.desktop;

import javafx.scene.paint.Color;
import org.openbullet.settings.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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

    private static final Map<String, String> DEFAULTS =
            SettingsMigration.prepare("{\"GeneralSettings\":{}}").uiSettings().desktop().colors();

    private final UserDataDirectoryProvider paths;
    private final UiSettingsReader reader;
    private final OpenBulletSettingsService service;

    Appearance(Path directory) {
        paths = new UserDataDirectoryProvider(directory, new UserDataSettingsOptions("."));
        reader = new UiSettingsReader(paths);
        service = new OpenBulletSettingsService(paths);
    }

    OpenBulletSettingsService service() { return service; }

    Path scenarios() { return paths.getPath("Scenarios"); }
    Path simulationReports() { return paths.getPath("SimulationReports"); }
    Path e2eRuns() { return paths.getPath("E2ERuns"); }

    Path database() { return paths.nativeDatabase(); }

    boolean hasDocument() { return !Files.notExists(paths.getPath("OpenBulletSettings.json"), NOFOLLOW_LINKS); }

    UiSettings load() throws IOException { return reader.load(); }

    List<String> names() throws IOException {
        return Files.notExists(paths.getPath("Themes"), NOFOLLOW_LINKS) ? List.of() : service.themes().names();
    }

    ThemeStore.Selection selection(UiSettings ui) throws IOException { return reader.themeSelection(ui); }

    void save(UiSettings previous, String theme, boolean wrap, Map<String, String> edits) throws IOException {
        save(previous, theme, wrap, edits, null);
    }

    void save(UiSettings previous, String theme, boolean wrap, Map<String, String> edits, char[] password)
            throws IOException {
        if (!previous.theme().equals(theme) && !"Default".equals(theme) && !names().contains(theme)) throw new IOException("Theme unavailable");
        var wpf = new TreeMap<String, String>();
        edits.forEach((key, rgba) -> wpf.put(key, "#" + rgba.substring(7) + rgba.substring(1, 7)));
        service.updateDesktop(previous.desktop(), theme, wrap, wpf, password);
    }

    String importTheme(Path source) throws IOException {
        String file = source.getFileName().toString();
        if (!file.endsWith(".css") || !Files.isRegularFile(source, NOFOLLOW_LINKS)
                || Files.size(source) > 262144) throw new IOException("Expected a small CSS file");
        var colors = overrides(Files.readString(source));
        if (colors.isEmpty()) throw new IOException("No supported colors");
        String name = file.substring(0, file.length() - 4);
        Files.createDirectories(paths.getPath("Themes"));
        service.themes().saveNew(name, stylesheet(colors));
        return name;
    }

    static void exportTheme(Path destination, Map<String, String> colors) throws IOException {
        if (!destination.getFileName().toString().endsWith(".css")) throw new IOException("Expected .css");
        Files.write(destination, stylesheet(colors), java.nio.file.StandardOpenOption.CREATE_NEW);
    }

    private static byte[] stylesheet(Map<String, String> colors) {
        var css = new StringBuilder(":root {\n");
        new TreeMap<>(colors).forEach((key, value) -> {
            String name = key.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase(Locale.ROOT);
            css.append("  --").append(name).append(": ").append(value).append(";\n");
        });
        return css.append("}\n").toString().getBytes(StandardCharsets.UTF_8);
    }

    record Palette(Map<String, String> colors, int overrides, List<String> invalid) {}

    Palette palette(UiSettings ui, String selected) throws IOException {
        String css = selected == null ? "" : new String(service.themes().read(selected),
                StandardCharsets.UTF_8);
        var colors = new TreeMap<String, String>();
        var invalid = new ArrayList<String>();
        ui.desktop().colors().forEach((key, raw) -> {
            try {
                colors.put(key, color(raw));
            } catch (IllegalArgumentException ex) {
                invalid.add(key);
                colors.put(key, color(DEFAULTS.get(key)));
            }
        });
        var overrides = overrides(css);
        colors.putAll(overrides);
        return new Palette(Map.copyOf(colors), overrides.size(), List.copyOf(invalid));
    }

    private static Map<String, String> overrides(String css) {
        var overrides = new TreeMap<String, String>();
        var variables = VARIABLE.matcher(css.replaceAll("(?s)/\\*.*?\\*/", ""));
        while (variables.find()) {
            String name = variables.group(1);
            String key = ALIASES.getOrDefault(name, name.replace("-", ""));
            for (String field : DEFAULTS.keySet()) {
                String hex = variables.group(2);
                if (field.equalsIgnoreCase(key) && List.of(4, 7, 9).contains(hex.length())) {
                    overrides.put(field, hex(Color.web(hex)));
                }
            }
        }
        return overrides;
    }

    static String hex(Color color) {
        return "#" + color.toString().substring(2).toUpperCase(Locale.ROOT);
    }

    static String color(String value) {
        // WPF uses alpha first, JavaFX uses alpha last.
        if (value.matches("#[0-9A-Fa-f]{8}")) value = "#" + value.substring(3) + value.substring(1, 3);
        if (value.matches("#[0-9A-Fa-f]{4}")) value = "#" + value.substring(2) + value.charAt(1);
        return hex(Color.web(value));
    }
}
