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
    void taczIsAnOptionalDependencyLoadedAfterTacz() throws Exception {
        final String toml = text("META-INF/neoforge.mods.toml");
        final int index = toml.indexOf("modId=\"tacz\"");
        assertTrue(index >= 0, "TACZ dependency is declared");
        final String section = toml.substring(index, Math.min(toml.length(), index + 220));
        assertTrue(section.contains("type=\"optional\""), section);
        assertTrue(section.contains("versionRange=\"[1.1,)\""), section);
        assertTrue(section.contains("ordering=\"AFTER\""), section);
        assertTrue(section.contains("side=\"BOTH\""), section);
    }

    @Test
    void readmeDocumentsOptionalCreateIntegration() throws Exception {
        final String readme = Files.readString(Path.of("README.md"), StandardCharsets.UTF_8);
        assertTrue(readme.contains("互換性"), "README has a compatibility section");
        assertTrue(readme.contains("Extendo Grip"), "README documents the Extendo Grip");
        assertTrue(readme.contains("レンチ"), "README documents the wrench");
        assertTrue(readme.contains("astrodock-1.12.3.jar"), "README names the current build output");
    }

    @Test
    void readmeDocumentsTaczAndLightweightLoading() throws Exception {
        final String readme = Files.readString(Path.of("README.md"), StandardCharsets.UTF_8);
        assertTrue(readme.contains("TACZ"), "README documents the TACZ integration");
        assertTrue(readme.contains("撃ち落とせます"), "README documents knocking players off handles");
        assertTrue(readme.contains("読み込みの軽量性"), "README has a loading weight section");
        assertTrue(readme.contains("Embeddium"), "README documents lightweight mod compatibility");
    }

    private static String text(final String classpath) throws Exception {
        try (InputStream stream = CompatibilityResourcesTest.class.getResourceAsStream("/" + classpath)) {
            assertNotNull(stream, classpath);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
