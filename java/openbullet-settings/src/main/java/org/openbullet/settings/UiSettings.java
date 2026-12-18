package org.openbullet.settings;

import java.util.Map;
import org.openbullet.settings.SettingsMigration.LocalPreferences;

/** One immutable UI snapshot. Only the explicit JSON projections belong in Web responses. */
public final class UiSettings {
    public record DesktopAppearance(String theme, String monacoTheme, boolean wordWrap, boolean playSoundOnHit,
                                    String backgroundImagePath, double backgroundOpacity, Map<String, String> colors) {
        public DesktopAppearance {
            colors = Map.copyOf(colors);
        }

        @Override public String toString() { return "DesktopAppearance"; }
    }

    private final transient LocalPreferences preferences;
    private final transient DesktopAppearance desktop;
    private final transient String limitedWebJson;
    private final transient String customizationWebJson;

    UiSettings(LocalPreferences preferences, CustomizationSettings appearance, String limitedWebJson) {
        this.preferences = preferences;
        desktop = appearance.desktop();
        this.limitedWebJson = limitedWebJson;
        customizationWebJson = appearance.webJson();
    }

    public LocalPreferences preferences() { return preferences; }
    public DesktopAppearance desktop() { return desktop; }
    public String theme() { return desktop.theme(); }
    public String limitedWebJson() { return limitedWebJson; }
    public String customizationWebJson() { return customizationWebJson; }

    @Override public String toString() { return "UiSettings"; }
}
