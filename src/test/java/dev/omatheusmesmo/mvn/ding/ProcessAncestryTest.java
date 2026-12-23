package dev.omatheusmesmo.mvn.ding;

import static dev.omatheusmesmo.mvn.ding.AgentDetector.AIDER;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CLINE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CONTINUE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.TRAE_AGENT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ProcessAncestryTest {

    private static final ProcessAncestry.Ancestor SHELL = process("/usr/bin/bash", "-c", "mvn verify");

    @ParameterizedTest
    @MethodSource("agentProcesses")
    void recognisesAgentPrograms(String expected, ProcessAncestry.Ancestor agent) {
        assertEquals(expected, recognise(SHELL, agent, process("/usr/bin/zsh")).orElseThrow());
    }

    static Stream<Arguments> agentProcesses() {
        return Stream.of(
                Arguments.of(AIDER, process("/usr/bin/python3.12", "/home/dev/.local/bin/aider", "--model", "x")),
                Arguments.of(AIDER, process("/usr/bin/python3", "-m", "aider")),
                Arguments.of(AIDER, process("/usr/bin/python", "-u", "-m", "aider.main")),
                Arguments.of(AIDER, process("/opt/homebrew/bin/Python", "/opt/tools/bin/aider")),
                Arguments.of(AIDER, process("/usr/bin/python3", "/venv/lib/python3.12/site-packages/aider/main.py")),
                Arguments.of(AIDER, process("C:\\Python312\\Scripts\\aider.exe")),
                Arguments.of(CLINE, process("/usr/lib/node_modules/@cline/cli-linux-x64/bin/cline")),
                Arguments.of(CLINE, process("C:\\npm\\node_modules\\@cline\\cli-windows-x64\\bin\\cline.exe")),
                Arguments.of(CLINE, process("/usr/bin/node", "/usr/lib/node_modules/cline/bin/cline")),
                Arguments.of(CLINE, process("/usr/bin/bun", "run", "/usr/lib/node_modules/@cline/cli/src/index.ts")),
                Arguments.of(CONTINUE, process("/usr/bin/node", "/usr/lib/node_modules/@continuedev/cli/dist/cn.js")),
                Arguments.of(CONTINUE, process(
                        "C:\\nodejs\\node.exe", "C:\\npm\\node_modules\\@continuedev\\cli\\dist\\cn.js")),
                Arguments.of(TRAE_AGENT, process("/usr/bin/python3", "/venv/bin/trae-cli", "run", "fix it")),
                Arguments.of(TRAE_AGENT, process("/venv/bin/trae-cli")));
    }

    @ParameterizedTest
    @MethodSource("lookAlikeProcesses")
    void ignoresEverythingElse(ProcessAncestry.Ancestor other) {
        assertTrue(recognise(SHELL, other).isEmpty());
    }

    static Stream<ProcessAncestry.Ancestor> lookAlikeProcesses() {
        return Stream.of(
                process("/usr/bin/raider"),
                process("/usr/bin/aider-install"),
                process("/usr/bin/decline"),
                process("/usr/bin/cn"),
                process("/usr/bin/goose"),
                process("/usr/share/code/code", "--ms-enable-electron-run-as-node"),
                process("/usr/bin/warp-terminal"),
                process("/opt/idea/bin/idea"),
                process("/opt/cursor/cursor"),
                process("/usr/bin/node", "/usr/bin/cn"),
                process("/usr/bin/node", "server.js", "/home/dev/cline"),
                process("/usr/bin/node", "cline"),
                process("/usr/bin/node", "-e", "/home/dev/cline"),
                process("/usr/bin/node", "/home/dev/projects/aider"),
                process("/usr/bin/python3", "/home/dev/projects/cline"),
                process("/usr/bin/python3", "/home/dev/build.py", "/home/dev/.local/bin/aider"),
                process("/usr/bin/python3", "-c", "/usr/bin/aider"),
                process("/usr/bin/python3", "-m", "aiderx"),
                process("/usr/bin/python3", "-m"),
                process("/usr/bin/ruby", "/usr/bin/aider"),
                process("/usr/bin/node"),
                process(""));
    }

    @Test
    void theNearestAgentWins() {
        assertEquals(CLINE, recognise(process("/usr/bin/cline"), process("/usr/bin/aider")).orElseThrow());
    }

    @Test
    void looksNoFurtherThanTheBound() {
        List<ProcessAncestry.Ancestor> shells = Stream.generate(() -> SHELL)
                .limit(ProcessAncestry.MAX_ANCESTORS - 1)
                .collect(Collectors.toList());
        ProcessAncestry.Ancestor aider = process("/usr/bin/aider");

        assertEquals(AIDER, ProcessAncestry.recognise(chain(shells, aider)).orElseThrow());
        assertTrue(ProcessAncestry.recognise(chain(shells, SHELL, aider)).isEmpty());
    }

    private static List<ProcessAncestry.Ancestor> chain(
            List<ProcessAncestry.Ancestor> nearest, ProcessAncestry.Ancestor... further) {
        return Stream.concat(nearest.stream(), Stream.of(further)).collect(Collectors.toList());
    }

    @Test
    void emptyChainHasNoAgent() {
        assertTrue(recognise().isEmpty());
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void resolvesTheLinkAPackageManagerStartsAScriptThrough(@TempDir Path directory) throws IOException {
        Path script = directory.resolve("node_modules/@continuedev/cli/dist/cn.js");
        Files.createDirectories(script.getParent());
        Files.createFile(script);
        Path link = Files.createSymbolicLink(directory.resolve("cn"), script);

        List<String> arguments =
                ProcessAncestry.withLinkedScriptResolved("/usr/bin/node", List.of(link.toString(), "-p"));

        assertEquals(CONTINUE, recognise(new ProcessAncestry.Ancestor("/usr/bin/node", arguments)).orElseThrow());
    }

    @Test
    void keepsArgumentsThatNameNoReadableScript() {
        List<String> missing = List.of("/no/such/script");

        assertEquals(missing, ProcessAncestry.withLinkedScriptResolved("/usr/bin/node", missing));
        assertEquals(missing, ProcessAncestry.withLinkedScriptResolved("/usr/bin/bash", missing));
    }

    private static Optional<String> recognise(ProcessAncestry.Ancestor... ancestors) {
        return ProcessAncestry.recognise(List.of(ancestors));
    }

    private static ProcessAncestry.Ancestor process(String executable, String... arguments) {
        return new ProcessAncestry.Ancestor(executable, List.of(arguments));
    }
}
