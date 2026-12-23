package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Proves on every operating system that real Maven loads the extension. An agent marker keeps the desktop quiet, so
 * only the debug line and the terminal line are asserted.
 */
class ExtensionLoadedIT {

    private static final Map<String, String> AGENT = Map.of("CLAUDECODE", "1");
    private static final String READY = "mvn-ding ready in ";

    @TempDir
    Path directory;

    private MavenFixture fixture;

    @BeforeEach
    void createFixture() throws IOException {
        fixture = new MavenFixture(directory);
    }

    @Test
    void projectExtensionsFileLoadsTheExtension() throws Exception {
        fixture.project();

        MavenFixture.Run run = fixture.build(AGENT, "validate", "-X");

        assertEquals(0, run.exitCode(), run.output());
        assertTrue(run.output().contains(READY), run.output());
    }

    @Test
    void userExtensionsFileLoadsTheExtension() throws Exception {
        fixture.brokenProject();
        fixture.removeExtension();
        MavenFixture.Run without = fixture.build(AGENT, "compile", "-X");
        fixture.installForUser();

        MavenFixture.Run with = fixture.build(AGENT, "compile", "-X");

        assertFalse(without.output().contains(READY), without.output());
        assertNotEquals(0, with.exitCode(), with.output());
        assertTrue(with.output().contains(READY), with.output());
        String line = with.pluginLines().stream()
                .filter(candidate -> candidate.startsWith("[WARNING] [mvn-ding] "))
                .findFirst()
                .orElseThrow(() -> new AssertionError(with.output()));
        assertTrue(line.contains("broken"), with.output());
    }
}
