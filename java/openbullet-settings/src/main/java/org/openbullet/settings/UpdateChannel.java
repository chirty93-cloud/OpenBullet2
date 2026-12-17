package org.openbullet.settings;

/** Local Core preference. UNKNOWN retains its original code in LocalPreferences. */
public enum UpdateChannel {
    RELEASE, STAGING, DISABLED, UNKNOWN;

    public static UpdateChannel fromCode(int code) {
        return switch (code) {
            case 0 -> RELEASE;
            case 1 -> STAGING;
            case 2 -> DISABLED;
            default -> UNKNOWN;
        };
    }
}
