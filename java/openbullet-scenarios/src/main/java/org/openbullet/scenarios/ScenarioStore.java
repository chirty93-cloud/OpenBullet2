package org.openbullet.scenarios;

import org.openbullet.simulation.ControlScenario;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

public final class ScenarioStore {
    private static final int LIMIT = 1_048_576;
    private ScenarioStore() {}

    public static ScenarioJson.Document read(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Expected a regular file");
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            var content = stream.readNBytes(LIMIT + 1);
            if (content.length > LIMIT) throw new IOException("Scenario exceeds size limit");
            return ScenarioJson.decode(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString());
        }
    }

    /** Publish only complete files and never replace the source, including on upgrade. */
    public static void saveAs(Path target, ControlScenario scenario) throws IOException {
        String json = ScenarioJson.encode(scenario);
        var temp = Files.createTempFile(target.toAbsolutePath().getParent(), ".scenario-", ".tmp");
        try {
            Files.writeString(temp, json, StandardCharsets.UTF_8);
            Files.createLink(target, temp);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
