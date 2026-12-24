package org.openbullet.settings;

import org.openbullet.settings.SettingsMigration.LocalPreferences;

import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;

/** Local UI settings for one trusted user data directory. No cached document or passphrase. */
public final class OpenBulletSettingsService {
    private final UiSettingsReader reader;
    private final LocalPreferencesStore preferences;
    private final CustomizationStore appearance;
    private final Path themeDirectory;
    private final PreferenceHistory history;

    public OpenBulletSettingsService(UserDataDirectoryProvider directories) {
        reader = new UiSettingsReader(directories);
        history = new PreferenceHistory(directories);
        preferences = new LocalPreferencesStore(directories.rootPath(), SettingsMigration::prepare);
        appearance = new CustomizationStore(directories.rootPath(), SettingsMigration::prepare);
        themeDirectory = directories.getPath("Themes");
    }

    /** Read one consistent snapshot for local preferences, appearance and both Web views. */
    public SettingsMigration load() throws IOException {
        return reader.loadDocument();
    }

    public LocalPreferences updatePreferences(String patch) throws IOException {
        return updatePreferences(patch, null);
    }

    public PreferenceHistory history() { return history; }

    public LocalPreferences updatePreferences(String patch, char[] password) throws IOException {
        return preferences.update(patch, history.backup(password));
    }

    public LocalPreferences restorePreferences() throws IOException {
        return preferences.restore();
    }

    /** Only the rollback file is encrypted. The caller retains ownership of the passphrase. */
    public LocalPreferences updatePreferencesEncrypted(String patch, char[] passphrase)
            throws IOException, GeneralSecurityException {
        return preferences.updateEncrypted(patch, passphrase);
    }

    public void verifyPreferencesEncrypted(char[] passphrase) throws IOException, GeneralSecurityException {
        preferences.verifyEncrypted(passphrase);
    }

    public LocalPreferences restorePreferencesEncrypted(char[] passphrase)
            throws IOException, GeneralSecurityException {
        return preferences.restoreEncrypted(passphrase);
    }

    public void createPreferencesBackup() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            if (history.exists()) throw new IOException("Use encrypted history");
            preferences.createBackup();
        }
    }

    public LocalPreferences savedPreferences() throws IOException {
        return preferences.savedPreferences();
    }

    public UiSettings.DesktopAppearance savedDesktop() throws IOException {
        return appearance.savedDesktop();
    }

    public void updateDesktop(UiSettings.DesktopAppearance expected, String theme, boolean wrap,
                              java.util.Map<String, String> colors) throws IOException {
        updateDesktop(expected, theme, wrap, colors, null);
    }

    public void updateDesktop(UiSettings.DesktopAppearance expected, String theme, boolean wrap,
                              java.util.Map<String, String> colors, char[] password) throws IOException {
        appearance.updateDesktop(expected, theme, wrap, java.util.Map.copyOf(colors), history.backup(password));
    }

    public CustomizationSettings updateAppearance(String webPatch) throws IOException {
        return appearance.update(webPatch);
    }

    public CustomizationSettings restoreAppearance() throws IOException {
        return appearance.restore();
    }

    public CustomizationSettings updateAppearanceEncrypted(String webPatch, char[] passphrase)
            throws IOException, GeneralSecurityException {
        return appearance.updateEncrypted(webPatch, passphrase);
    }

    public void verifyAppearanceEncrypted(char[] passphrase) throws IOException, GeneralSecurityException {
        appearance.verifyEncrypted(passphrase);
    }

    public CustomizationSettings restoreAppearanceEncrypted(char[] passphrase)
            throws IOException, GeneralSecurityException {
        return appearance.restoreEncrypted(passphrase);
    }

    /** Open on demand so installations without a Themes directory can still edit settings. */
    public ThemeStore themes() throws IOException {
        return new ThemeStore(themeDirectory);
    }

    /** Check the configured name against the current directory without reading CSS. */
    public ThemeStore.Selection themeSelection() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            return themes().selection(load().theme());
        }
    }

    /** Resolve appearance and read the stylesheet under the same JVM-local lock. */
    public byte[] selectedThemeCss() throws IOException {
        synchronized (SettingsFiles.LOCK) {
            return themes().selected(appearance.load());
        }
    }
}
