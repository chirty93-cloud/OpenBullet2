package org.openbullet.settings;

import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;

/**
 * One encrypted snapshot of the complete local settings document.
 * The caller owns the passphrase and should clear it after use.
 */
public final class SettingsBackup {
    private final Path document;
    private final Path snapshot;

    public SettingsBackup(Path directory) {
        document = SettingsFiles.document(directory);
        snapshot = document.resolveSibling("OpenBulletSettings.json.enc");
    }

    /** Explicitly replaces the previous snapshot, preserving the original UTF-8 bytes. */
    public void save(char[] passphrase) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            byte[] plaintext = SettingsFiles.read(document);
            try {
                validate(plaintext);
                SettingsFiles.replace(snapshot, SettingsCipher.DOCUMENT.encrypt(plaintext, passphrase));
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    /** Checks authentication and document validity without writing any files. */
    public void verify(char[] passphrase) throws IOException, GeneralSecurityException {
        recover(passphrase, false);
    }

    /** Overwrites all sections, including later changes, only after successful verification. */
    public void restore(char[] passphrase) throws IOException, GeneralSecurityException {
        recover(passphrase, true);
    }

    private void recover(char[] passphrase, boolean restore) throws IOException, GeneralSecurityException {
        synchronized (SettingsFiles.LOCK) {
            byte[] bytes = SettingsFiles.read(snapshot);
            byte[] plaintext = SettingsCipher.DOCUMENT.decrypt(bytes, passphrase);
            try {
                validate(plaintext);
                if (restore) SettingsFiles.replace(document, plaintext);
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    private static void validate(byte[] bytes) throws IOException {
        CustomizationSettings.fromDocument(SettingsFiles.decode(bytes));
    }
}
