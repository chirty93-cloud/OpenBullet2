package org.openbullet.info;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ApplicationInfoTest {
    @Test void licenseMatchesRepositoryIncludingCopyrightAndWarranty() throws Exception {
        assertEquals(Files.readString(Path.of("../../LICENSE")), ApplicationInfo.license());
    }

    @Test void buildVersionIsResolvedByMaven() {
        assertTrue(ApplicationInfo.buildVersion().matches("[0-9]+[.][0-9]+[.][0-9]+([-+].+)?"));
    }

    @Test void contributorsAreNamesWithoutLinks() {
        var names = ApplicationInfo.contributors();
        assertTrue(names.contains("Ruri"));
        assertTrue(names.stream().noneMatch(n -> n.isBlank() || n.contains("https://")));
    }
}
