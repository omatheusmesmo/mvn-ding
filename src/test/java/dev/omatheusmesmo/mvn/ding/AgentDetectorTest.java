package dev.omatheusmesmo.mvn.ding;

import static dev.omatheusmesmo.mvn.ding.AgentDetector.AIDER;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.AMAZON_Q;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.AMP;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.ANTIGRAVITY;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.AUGGIE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CLAUDE_CODE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CLINE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CODEX;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.COPILOT_CLI;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.COPILOT_VSCODE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CRUSH;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CURSOR;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.DEVIN;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.GEMINI_CLI;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.GOOSE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.GROK_BUILD;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.JUNIE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.KILO;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.KIRO;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.MISTRAL_VIBE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.OPENCLAW;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.OPENCODE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.OPENHANDS;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.PI;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.QODER;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.QWEN_CODE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.UNKNOWN;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.WARP;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.WINDSURF;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class AgentDetectorTest {

    @ParameterizedTest
    @ValueSource(strings = {"KILO", "KILOCODE_VERSION"})
    void detectsKilo(String marker) {
        assertEquals(KILO, AgentDetector.detect(Map.of(marker, "1")).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLAUDECODE", "CLAUDE_CODE_ENTRYPOINT"})
    void detectsClaudeCode(String marker) {
        assertEquals(CLAUDE_CODE, AgentDetector.detect(Map.of(marker, "cli")).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"OPENCODE", "OPENCODE_SESSION_ID"})
    void detectsOpencode(String marker) {
        assertEquals(OPENCODE, AgentDetector.detect(Map.of(marker, "1")).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"CODEX_THREAD_ID", "CODEX_SESSION_ID", "CODEX_CI"})
    void detectsCodex(String marker) {
        assertEquals(CODEX, AgentDetector.detect(Map.of(marker, "1")).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"CURSOR_AGENT", "CURSOR_CONVERSATION_ID"})
    void detectsCursor(String marker) {
        assertEquals(CURSOR, AgentDetector.detect(Map.of(marker, "1")).orElseThrow());
    }

    @Test
    void detectsGeminiCli() {
        assertEquals(GEMINI_CLI, AgentDetector.detect(Map.of("GEMINI_CLI", "1")).orElseThrow());
    }

    @Test
    void detectsCopilotCli() {
        assertEquals(COPILOT_CLI, AgentDetector.detect(Map.of("COPILOT_CLI", "1")).orElseThrow());
    }

    @Test
    void detectsGoose() {
        assertEquals(GOOSE, AgentDetector.detect(Map.of("GOOSE_TERMINAL", "1")).orElseThrow());
    }

    @Test
    void detectsJunie() {
        assertEquals(JUNIE, AgentDetector.detect(Map.of("JUNIE_SHIM_PATH", "/usr/local/bin/junie")).orElseThrow());
    }

    @Test
    void detectsAntigravity() {
        assertEquals(ANTIGRAVITY, AgentDetector.detect(Map.of("ANTIGRAVITY_AGENT", "1")).orElseThrow());
    }

    @Test
    void detectsPi() {
        assertEquals(PI, AgentDetector.detect(Map.of("PI_CODING_AGENT", "true")).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"AmazonQ-For-CLI Version/1.19.7", "AWS_Lambda_java21 AmazonQ-For-CLI Version/1.19.7"})
    void detectsAmazonQ(String value) {
        assertEquals(AMAZON_Q, AgentDetector.detect(Map.of("AWS_EXECUTION_ENV", value)).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"CloudShell", "AWS_Lambda_java21", "AWS_ECS_FARGATE"})
    void otherAwsExecutionEnvironmentsAreNotAmazonQ(String value) {
        assertTrue(AgentDetector.detect(Map.of("AWS_EXECUTION_ENV", value)).isEmpty());
    }

    @Test
    void detectsMistralVibe() {
        assertEquals(MISTRAL_VIBE, AgentDetector.detect(Map.of("VIBE_SESSION", "1")).orElseThrow());
    }

    @Test
    void detectsGrokBuild() {
        assertEquals(GROK_BUILD, AgentDetector.detect(Map.of("GROK_AGENT", "1")).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"my-custom-agent", "/home/dev/.grok/agents/reviewer.md", "0"})
    void grokAgentProfileSelectionIsNotAMarker(String value) {
        assertTrue(AgentDetector.detect(Map.of("GROK_AGENT", value)).isEmpty());
    }

    @Test
    void detectsWindsurf() {
        assertEquals(WINDSURF, AgentDetector.detect(Map.of("WINDSURF_CASCADE_TERMINAL", "1")).orElseThrow());
    }

    @Test
    void detectsWarp() {
        assertEquals(WARP, AgentDetector.detect(Map.of("OZ_HARNESS", "oz")).orElseThrow());
    }

    @Test
    void warpWithAnotherValueIsNotAMarker() {
        assertTrue(AgentDetector.detect(Map.of("OZ_HARNESS", "0")).isEmpty());
    }

    @Test
    void detectsCline() {
        assertEquals(CLINE, AgentDetector.detect(Map.of("CLINE_ACTIVE", "true")).orElseThrow());
    }

    @Test
    void clineWithAnotherValueIsNotAMarker() {
        assertTrue(AgentDetector.detect(Map.of("CLINE_ACTIVE", "0")).isEmpty());
    }

    @Test
    void detectsClineCliThroughItsWrapper() {
        Map<String, String> environment =
                Map.of("CLINE_WRAPPER_PATH", "/usr/lib/node_modules/cline/bin/cline");

        assertEquals(CLINE, AgentDetector.detect(environment).orElseThrow());
    }

    @ParameterizedTest
    @CsvSource({
            "AMP_CURRENT_THREAD_ID, T-1234, amp",
            "QWEN_CODE, 1, qwen-code",
            "CRUSH, 1, crush",
            "AUGMENT_AGENT, 1, auggie",
            "AGENT_CONTEXT_OUT, /tmp/context, kiro",
            "AGENT_DISPLAY_OUT, /tmp/display, kiro",
            "QODER_AGENT, 1, qoder",
            "AI_AGENT, openhands, openhands",
            "AI_AGENT, devin_2026.12.1_agent, devin",
            "OPENCLAW_SHELL, exec, openclaw",
            "COPILOT_AGENT, 1, copilot-vscode"
    })
    void detectsAgentsKnownFromDocumentationOrSource(String marker, String value, String expected) {
        assertEquals(expected, AgentDetector.detect(Map.of(marker, value)).orElseThrow());
    }

    @ParameterizedTest
    @CsvSource({
            "QWEN_CODE, 0",
            "CRUSH, /home/dev/crush",
            "AUGMENT_AGENT, false",
            "OPENCLAW_SHELL, tui-local",
            "OPENCLAW_SHELL, acp-client",
            "COPILOT_AGENT, 0",
            "CLINE_WRAPPER_PATH, /opt/other/bin/tool"
    })
    void otherValuesOfThoseVariablesAreNotMarkers(String variable, String value) {
        assertTrue(AgentDetector.detect(Map.of(variable, value)).isEmpty());
    }

    @Test
    void ampWinsOverTheClaudeCodeMarkerItSetsItself() {
        Map<String, String> environment = Map.of("CLAUDECODE", "1", "AGENT", AMP, "AMP_CURRENT_THREAD_ID", "T-1");

        assertEquals(AMP, AgentDetector.detect(environment).orElseThrow());
    }

    @Test
    void kiroWinsOverTheAmazonQMarkerOfItsPredecessor() {
        Map<String, String> environment =
                Map.of("AGENT_CONTEXT_OUT", "/tmp/context", "AWS_EXECUTION_ENV", "AmazonQ-For-CLI");

        assertEquals(KIRO, AgentDetector.detect(environment).orElseThrow());
    }

    @Test
    void copilotCliStartedInAVsCodeAgentTerminalIsCopilotCli() {
        Map<String, String> environment = Map.of("COPILOT_CLI", "1", "COPILOT_AGENT", "1");

        assertEquals(COPILOT_CLI, AgentDetector.detect(environment).orElseThrow());
    }

    @Test
    void detectsKiloBeforeOpencode() {
        Map<String, String> environment = Map.of("OPENCODE", "1", "KILO", "1");

        assertEquals(KILO, AgentDetector.detect(environment).orElseThrow());
    }

    @ParameterizedTest
    @MethodSource("conflictingEnvironments")
    void conflictingMarkersResolveToUnknown(Map<String, String> environment) {
        assertEquals(UNKNOWN, AgentDetector.detect(environment).orElseThrow());
    }

    static Stream<Arguments> conflictingEnvironments() {
        return Stream.of(
                Arguments.of(Map.of("CLAUDECODE", "1", "CURSOR_AGENT", "1")),
                Arguments.of(Map.of("OPENCODE", "1", "CODEX_THREAD_ID", "thread")),
                Arguments.of(Map.of("KILO", "1", "CLAUDECODE", "1")),
                Arguments.of(Map.of("KILO", "1", "OPENCODE", "1", "CURSOR_AGENT", "1")),
                Arguments.of(Map.of("GEMINI_CLI", "1", "COPILOT_CLI", "1")));
    }

    @ParameterizedTest
    @CsvSource({
            "kilo, kilo",
            "CLAUDE-CODE, claude-code",
            "opencode, opencode",
            "codex, codex",
            "cursor, cursor",
            "gemini-cli, gemini-cli",
            "copilot-cli, copilot-cli",
            "goose, goose",
            "junie, junie",
            "antigravity, antigravity",
            "pi, pi",
            "amazon-q, amazon-q",
            "mistral-vibe, mistral-vibe",
            "grok-build, grok-build",
            "windsurf, windsurf",
            "warp, warp",
            "cline, cline",
            "amp, amp",
            "qwen-code, qwen-code",
            "crush, crush",
            "auggie, auggie",
            "kiro, kiro",
            "qoder, qoder",
            "openhands, openhands",
            "devin, devin",
            "openclaw, openclaw",
            "copilot-vscode, copilot-vscode"
    })
    void genericMarkersMapToCanonicalNames(String value, String expected) {
        assertEquals(expected, AgentDetector.detect(Map.of("AI_AGENT", value)).orElseThrow());
        assertEquals(expected, AgentDetector.detect(Map.of("AGENT", value)).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "true", "build-01", "something-else"})
    void anyAiAgentValueIsAnAgent(String value) {
        assertEquals(UNKNOWN, AgentDetector.detect(Map.of("AI_AGENT", value)).orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "true", "build-01", "something-else", " "})
    void bareAgentWithoutAKnownNameIsNotAnAgent(String value) {
        assertTrue(AgentDetector.detect(Map.of("AGENT", value)).isEmpty());
    }

    @Test
    void opencodeStaysDetectedThroughItsOwnMarker() {
        Map<String, String> environment = Map.of("AGENT", "1", "OPENCODE", "1");

        assertEquals(OPENCODE, AgentDetector.detect(environment).orElseThrow());
    }

    @Test
    void knownBareAgentNameWinsOverAnUnnamedAiAgent() {
        Map<String, String> environment = Map.of("AI_AGENT", "1", "AGENT", CODEX);

        assertEquals(CODEX, AgentDetector.detect(environment).orElseThrow());
    }

    @Test
    void versionedGenericValueResolvesToItsAgent() {
        Map<String, String> environment = Map.of("AI_AGENT", "claude-code_2-1-337_agent");

        assertEquals(CLAUDE_CODE, AgentDetector.detect(environment).orElseThrow());
    }

    @Test
    void namelessGenericMarkerDoesNotHideANamedOne() {
        Map<String, String> environment = Map.of("AGENT", "1", "AI_AGENT", OPENCODE);

        assertEquals(OPENCODE, AgentDetector.detect(environment).orElseThrow());
    }

    @Test
    void unrelatedVariablesSharingAPrefixAreIgnored() {
        Map<String, String> environment = Map.of("GEMINI_API_KEY", "key", "OPENCODE_ZELLIJ_COOLDOWN_MS", "10", "SSH_AGENT_PID", "1");

        assertTrue(AgentDetector.detect(environment).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"GOOSE_PROVIDER", "GOOSE_MODEL", "JUNIE_DATA", "JUNIE_VERSION", "ANTIGRAVITY_DISABLE_EMBEDDED_RIPGREP", "AGY_CLI_HIDE_LOGO", "PI_CODING_AGENT_DIR", "VIBE_HOME", "VIBE_SESSION_LOGGING__ENABLED"})
    void configurationVariablesAreNotMarkers(String variable) {
        assertTrue(AgentDetector.detect(Map.of(variable, "1")).isEmpty());
    }

    @Test
    void namedAiAgentWinsOverAnotherBareAgentName() {
        Map<String, String> environment = Map.of("AI_AGENT", KILO, "AGENT", OPENCODE);

        assertEquals(KILO, AgentDetector.detect(environment).orElseThrow());
    }

    @Test
    void namedAiAgentWinsOverTheMarkersOfTheAgentThatLaunchedIt() {
        Map<String, String> environment = Map.of("AI_AGENT", CODEX, "CLAUDECODE", "1", "CURSOR_AGENT", "1");

        assertEquals(CODEX, AgentDetector.detect(environment).orElseThrow());
    }

    @Test
    void unnamedAiAgentLosesToAVendorMarker() {
        Map<String, String> environment = Map.of("AI_AGENT", "something-else", "CLAUDECODE", "1");

        assertEquals(CLAUDE_CODE, AgentDetector.detect(environment).orElseThrow());
    }

    @Test
    void nestedVendorMarkersStayUnknownWhateverAiAgentAndAgentSayWithoutNamingAnAgent() {
        Map<String, String> environment =
                Map.of("CLAUDECODE", "1", "CODEX_CI", "1", "AI_AGENT", "1", "AGENT", CODEX);

        assertEquals(UNKNOWN, AgentDetector.detect(environment).orElseThrow());
    }

    @ParameterizedTest
    @CsvSource({
            "codex, codex",
            "' Claude-Code ', claude-code",
            "My_Wrapper.v2, my_wrapper.v2",
            "claude-code_2, claude-code_2"
    })
    void overrideBeatsEveryMarker(String override, String expected) {
        Map<String, String> environment = Map.of("AI_AGENT", KILO, "GEMINI_CLI", "1", "AGENT", OPENCODE);
        Map<String, String> withVariable = new HashMap<>(environment);
        withVariable.put("MVN_DING_AGENT", override);

        assertEquals(expected, AgentDetector.detect(environment, override).orElseThrow());
        assertEquals(expected, AgentDetector.detect(withVariable).orElseThrow());
    }

    @Test
    void overrideDeclaresAnAgentWithoutAnyEnvironment() {
        assertEquals("aider", AgentDetector.detect(Map.of(), "aider").orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "two words", "a=b", "agent/1", "agént",
            "a2345678901234567890123456789012345678901234567890123456789012345"})
    void invalidOverrideIsIgnored(String override) {
        Map<String, String> environment = Map.of("CLAUDECODE", "1", "MVN_DING_AGENT", override);

        assertEquals(CLAUDE_CODE, AgentDetector.detect(environment, override).orElseThrow());
    }

    @Test
    void noneMeansAPersonStartedTheBuild() {
        Map<String, String> environment = Map.of("AI_AGENT", CODEX, "CLAUDECODE", "1", "AGENT", KILO);
        Map<String, String> withVariable = Map.of("CLAUDECODE", "1", "MVN_DING_AGENT", "NONE");

        assertTrue(AgentDetector.detect(environment, "none").isEmpty());
        assertTrue(AgentDetector.detect(withVariable).isEmpty());
    }

    @Test
    void overridePropertyBeatsTheVariable() {
        Map<String, String> environment = Map.of("MVN_DING_AGENT", CODEX);

        assertEquals(CURSOR, AgentDetector.detect(environment, CURSOR).orElseThrow());
        assertTrue(AgentDetector.detect(environment, "none").isEmpty());
        assertEquals(CODEX, AgentDetector.detect(environment, "not valid").orElseThrow());
    }

    @Test
    void everyRegisteredNameResolvesThroughTheGenericMarkers() {
        for (AgentRegistry.Agent agent : AgentRegistry.AGENTS) {
            assertEquals(agent.name(), AgentDetector.detect(Map.of("AI_AGENT", agent.name())).orElseThrow());
            assertEquals(agent.name(), AgentDetector.detect(Map.of("AGENT", agent.name())).orElseThrow());
            assertTrue(agent.supersedes().stream().allMatch(AgentRegistry::isRegistered), agent.name());
        }
    }

    @Test
    void ancestryFillsInWhenNothingElseDecides() {
        Map<String, String> environment = Map.of("AGENT", "1", "PATH", "/usr/bin");

        assertEquals(
                AIDER, AgentDetector.detect(environment, null, () -> Optional.of(AIDER)).orElseThrow());
    }

    @ParameterizedTest
    @CsvSource({
            "AI_AGENT, codex, codex",
            "CLAUDECODE, 1, claude-code",
            "AGENT, goose, goose",
            "AI_AGENT, something-else, unknown",
            "MVN_DING_AGENT, cursor, cursor"
    })
    void ancestryIsNotAskedWhenTheEnvironmentDecides(String variable, String value, String expected) {
        Optional<String> agent = AgentDetector.detect(Map.of(variable, value), null, () -> fail("walked"));

        assertEquals(expected, agent.orElseThrow());
    }

    @Test
    void noneSkipsTheAncestry() {
        assertTrue(AgentDetector.detect(Map.of(), "none", () -> fail("walked")).isEmpty());
        assertTrue(AgentDetector.detect(Map.of("MVN_DING_AGENT", "none"), null, () -> fail("walked"))
                .isEmpty());
    }

    @Test
    void noMarkerProducesNoDetection() {
        assertTrue(AgentDetector.detect(Map.of()).isEmpty());
        assertTrue(AgentDetector.detect(Map.of("PATH", "/usr/bin")).isEmpty());
        assertTrue(AgentDetector.detect(Map.of("AI_AGENT", " ")).isEmpty());
    }
}
