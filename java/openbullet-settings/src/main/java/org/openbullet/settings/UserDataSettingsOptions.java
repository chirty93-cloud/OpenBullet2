package org.openbullet.settings;

/** Effective Settings:UserDataFolder after the host applies configuration overrides. */
public record UserDataSettingsOptions(String userDataFolder) {
    public static final String SECTION_NAME = "Settings";
    public static final String DEFAULT_USER_DATA_FOLDER = "UserData";

    public UserDataSettingsOptions() {
        this(DEFAULT_USER_DATA_FOLDER);
    }

    public UserDataSettingsOptions {
        if (userDataFolder == null || userDataFolder.codePoints().allMatch(UserDataSettingsOptions::whiteSpace)) {
            userDataFolder = DEFAULT_USER_DATA_FOLDER;
        }
    }

    // Match .NET Char.IsWhiteSpace, including non-breaking spaces and NEXT LINE.
    private static boolean whiteSpace(int c) {
        return Character.isSpaceChar(c) || c == 0x85 || (c >= 9 && c <= 13);
    }
}
