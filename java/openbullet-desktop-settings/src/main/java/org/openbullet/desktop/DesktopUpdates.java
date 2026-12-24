package org.openbullet.desktop;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.openbullet.settings.UpdateChannel;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/** Never use a URL supplied by release metadata. */
final class DesktopUpdates {
    private static final String REPO = "chirty93-cloud/OpenBullet2";
    private static final String PREFIX = "desktop-v";
    private static final Pattern VERSION = Pattern.compile("(0|[1-9][0-9]{0,4})(\\.(0|[1-9][0-9]{0,4})){2}");
    private static final int LIMIT = 2 * 1024 * 1024;

    @FunctionalInterface interface Feed { String read() throws IOException; }

    static String page(String version) {
        if (!VERSION.matcher(version).matches()) throw new IllegalArgumentException();
        return "https://github.com/" + REPO + "/releases/tag/" + PREFIX + version;
    }

    static String fetch() throws IOException {
        var url = URI.create("https://api.github.com/repos/" + REPO + "/releases?per_page=100");
        var connection = (HttpsURLConnection) url.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "OpenBulletDesktop");
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Release feed unavailable");
            try (var stream = connection.getInputStream()) {
                var bytes = stream.readNBytes(LIMIT + 1);
                if (bytes.length > LIMIT) throw new IOException("Oversized release feed");
                return new String(bytes, StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    static Optional<String> check(String current, UpdateChannel channel, Feed feed) throws IOException {
        if (current == null || !VERSION.matcher(current).matches()
                || channel == UpdateChannel.DISABLED || channel == UpdateChannel.UNKNOWN) return Optional.empty();
        String latest = current;
        for (var item : JsonParser.parseString(feed.read()).getAsJsonArray()) {
            var release = item.getAsJsonObject();
            String tag = release.get("tag_name").getAsString();
            if (!tag.startsWith(PREFIX)) continue;
            String version = tag.substring(PREFIX.length());
            if (!VERSION.matcher(version).matches() || !flag(release, "draft", false)
                    || !(flag(release, "prerelease", false)
                    || channel == UpdateChannel.STAGING && flag(release, "prerelease", true))) continue;
            if (java.util.Arrays.compare(parts(version), parts(latest)) <= 0) continue;
            var assets = new HashSet<String>();
            for (var asset : release.getAsJsonArray("assets"))
                assets.add(asset.getAsJsonObject().get("name").getAsString());
            String suffix = java.io.File.separatorChar == '\\' ? "windows-x64.msi" : "linux-x64.deb";
            if (assets.contains("SHA256SUMS") && assets.contains("SHA256SUMS.asc")
                    && assets.contains("OpenBulletDesktop-" + version + "-" + suffix)) latest = version;
        }
        return latest.equals(current) ? Optional.empty() : Optional.of(latest);
    }

    static int[] parts(String version) {
        if (!VERSION.matcher(version).matches()) throw new IllegalArgumentException();
        return java.util.Arrays.stream(version.split("[.]")).mapToInt(Integer::parseInt).toArray();
    }

    private static boolean flag(JsonObject release, String key, boolean value) {
        var field = release.get(key);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isBoolean()
                && field.getAsBoolean() == value;
    }
}
