package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class CompatibilityResourcesTest {
    @Test
    void createIsAnOptionalDependencyLoadedAfterCreate() throws Exception {
        final String toml = text("META-INF/neoforge.mods.toml");
        final int index = toml.indexOf("modId=\"create\"");
        assertTrue(index >= 0, "Create dependency is declared");
        final String section = toml.substring(index, Math.min(toml.length(), index + 220));
        assertTrue(section.contains("type=\"optional\""), section);
        assertTrue(section.contains("versionRange=\"[6,)\""), section);
        assertTrue(section.contains("ordering=\"AFTER\""), section);
        assertTrue(section.contains("side=\"BOTH\""), section);
    }

    @Test
    void readmeDocumentsOptionalCreateIntegration() throws Exception {
        final String readme = Files.readString(Path.of("README.md"), StandardCharsets.UTF_8);
        assertTrue(readme.contains("互換性"), "README has a compatibility section");
        assertTrue(readme.contains("Extendo Grip"), "README documents the Extendo Grip");
        assertTrue(readme.contains("レンチ"), "README documents the wrench");
        assertTrue(readme.contains("astrodock-1.10.0.jar"), "README names the current build output");
    }

    private static String text(final String classpath) throws Exception {
        try (InputStream stream = CompatibilityResourcesTest.class.getResourceAsStream("/" + classpath)) {
            assertNotNull(stream, classpath);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
