package org.openbullet.desktop;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.openbullet.settings.UpdateChannel;
import static org.junit.jupiter.api.Assertions.*;

class DesktopUpdatesTest {
    private static String release(String version, boolean preview) {
        return """
            {"tag_name":"desktop-v%1$s","draft":false,"prerelease":%2$b,
             "assets":[{"name":"SHA256SUMS"},{"name":"SHA256SUMS.asc"},
               {"name":"OpenBulletDesktop-%1$s-windows-x64.msi"},
               {"name":"OpenBulletDesktop-%1$s-linux-x64.deb"}]}
            """.formatted(version, preview);
    }

    @Test void disabledAndUnrecognizedChannelsDoNotConnect() throws Exception {
        for (var channel : new UpdateChannel[]{UpdateChannel.DISABLED, UpdateChannel.UNKNOWN})
            assertTrue(DesktopUpdates.check("0.1.2", channel, () -> fail("Network access")).isEmpty());
        assertTrue(DesktopUpdates.check(null, UpdateChannel.RELEASE, () -> fail("Unpackaged")).isEmpty());
    }

    @Test void sortsNumericallyAndFiltersChannels() throws Exception {
        DesktopUpdates.Feed feed = () -> "[" + String.join(",", release("0.10.0", false),
                release("1.0.0", true), release("0.9.9", false)) + "]";
        assertEquals("0.10.0", DesktopUpdates.check("0.1.2", UpdateChannel.RELEASE, feed).orElseThrow());
        assertEquals("1.0.0", DesktopUpdates.check("0.1.2", UpdateChannel.STAGING, feed).orElseThrow());
        assertTrue(DesktopUpdates.check("0.10.0", UpdateChannel.RELEASE, feed).isEmpty());
    }

    @Test void skipsDraftsForeignTagsAndMissingSignatures() throws Exception {
        var entry = release("2.0.0", false);
        var feed = "[" + String.join(",", entry.replace("desktop-v", "v"),
                entry.replace("SHA256SUMS.asc", "missing"), entry.replace("false", "true"),
                release("2.0.0/redirect", false)) + "]";
        assertTrue(DesktopUpdates.check("0.1.2", UpdateChannel.STAGING, () -> feed).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> DesktopUpdates.page("1.2.3/redirect"));
    }

    @Test void feedFailureCannotSuggestAnUpdate() {
        assertThrows(IOException.class, () -> DesktopUpdates.check("0.1.2", UpdateChannel.RELEASE,
                () -> { throw new IOException("offline"); }));
        assertThrows(RuntimeException.class, () -> DesktopUpdates.check("0.1.2", UpdateChannel.RELEASE, () -> "{}"));
    }
}
