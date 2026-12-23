package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DingConfigLoaderTest {

    @TempDir
    Path directory;

    @Test
    void missingFileProducesDefaults() {
        DingConfig config = load(directory.resolve("absent.properties"), absentUserFile(), Map.of(), new Properties());

        assertEquals(DingConfig.defaults(), config);
    }

    @Test
    void fileOverridesDefaults() throws IOException {
        DingConfig config = load("ding.mode=off", Map.of(), new Properties());

        assertEquals(DingMode.OFF, config.mode());
    }

    @Test
    void environmentOverridesFile() throws IOException {
        DingConfig config =
                load("ding.mode=off", Map.of("MVN_DING_MODE", "on"), new Properties());

        assertEquals(DingMode.ON, config.mode());
    }

    @Test
    void commandLineOverridesEnvironmentAndFile() throws IOException {
        DingConfig config = load(
                "ding.mode=off",
                Map.of("MVN_DING_MODE", "on"),
                properties("ding.mode", "AUTO"));

        assertEquals(DingMode.AUTO, config.mode());
    }

    @Test
    void invalidModeFallsThroughToTheNextSource() throws IOException {
        DingConfig config = load(
                "ding.mode=off",
                Map.of("MVN_DING_MODE", "loud"),
                properties("ding.mode", " "));

        assertEquals(DingMode.OFF, config.mode());
    }

    @Test
    void invalidModeEverywhereResolvesToAuto() throws IOException {
        DingConfig config = load("ding.mode=sometimes", Map.of(), new Properties());

        assertEquals(DingMode.AUTO, config.mode());
    }

    @Test
    void detailAndHistoryAreReadFromEverySource() throws IOException {
        DingConfig file = load("ding.detail=short\nding.history=off", Map.of(), new Properties());
        DingConfig environment = load(
                "ding.detail=short", Map.of("MVN_DING_DETAIL", "full", "MVN_DING_HISTORY", "off"), new Properties());
        DingConfig commandLine = load(
                "", Map.of("MVN_DING_DETAIL", "full"), properties("ding.detail", "short"));

        assertEquals(DingDetail.SHORT, file.detail());
        assertFalse(file.history());
        assertEquals(DingDetail.FULL, environment.detail());
        assertFalse(environment.history());
        assertEquals(DingDetail.SHORT, commandLine.detail());
        assertTrue(commandLine.history());
    }

    @Test
    void personalityIsReadFromEverySourceAndDefaultsToClassic() throws IOException {
        Map<String, String> environment = Map.of("MVN_DING_PERSONALITY", "dry");

        assertEquals("classic", load("", Map.of(), new Properties()).personality());
        assertEquals("hype", load("ding.personality=hype", Map.of(), new Properties()).personality());
        assertEquals("dry", load("ding.personality=hype", environment, new Properties()).personality());
        assertEquals(
                "packs/mine.properties",
                load("ding.personality=hype", environment, properties("ding.personality", "packs/mine.properties"))
                        .personality());
    }

    @Test
    void soundIsOnByDefaultAndFollowsPrecedence() throws IOException {
        assertTrue(load("", Map.of(), new Properties()).sound());
        assertFalse(load("ding.sound=off", Map.of(), new Properties()).sound());
        assertTrue(load("ding.sound=off", Map.of("MVN_DING_SOUND", "on"), new Properties())
                .sound());
        assertFalse(load(
                        "ding.sound=on",
                        Map.of("MVN_DING_SOUND", "on"),
                        properties("ding.sound", "off"))
                .sound());
    }

    @Test
    void thresholdIsReadAsIso8601() throws IOException {
        DingConfig config = load("ding.slow-build-threshold=PT5M", Map.of(), new Properties());

        assertEquals(Optional.of(Duration.ofMinutes(5)), config.slowBuildThreshold());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5m", "soon", "PT0S", "PT-3S"})
    void unusableThresholdIsIgnored(String value) throws IOException {
        DingConfig config = load("ding.slow-build-threshold=" + value, Map.of(), new Properties());

        assertTrue(config.slowBuildThreshold().isEmpty());
    }

    @Test
    void agentPoliciesComeFromTheFileAndSkipInvalidOnes() throws IOException {
        DingConfig config = load(
                """
                ding.agents.claude-code=desktop-off
                ding.agents.opencode=on
                ding.agents.codex=off
                ding.agents.cursor=maybe
                """,
                Map.of(),
                new Properties());

        assertEquals(
                Map.of(
                        "claude-code", AgentPolicy.DESKTOP_OFF,
                        "opencode", AgentPolicy.ON,
                        "codex", AgentPolicy.OFF),
                config.agentPolicies());
        assertEquals(AgentPolicy.LONG_BUILDS, config.policyFor("cursor"));
    }

    @Test
    void allAgentsPolicyCanComeFromTheFile() throws IOException {
        DingConfig config = load("ding.agents=on", Map.of(), new Properties());

        assertEquals(AgentPolicy.ON, config.policyFor("codex"));
        assertEquals(AgentPolicy.ON, config.policyFor(AgentDetector.UNKNOWN));
    }

    @Test
    void allAgentsPolicyFromTheEnvironmentOverridesTheFile() throws IOException {
        DingConfig config = load("ding.agents=on", Map.of("MVN_DING_AGENTS", "off"), new Properties());

        assertEquals(AgentPolicy.OFF, config.policyFor("codex"));
    }

    @Test
    void allAgentsPolicyFromTheCommandLineOverridesEnvironmentAndFile() throws IOException {
        DingConfig config = load(
                "ding.agents=off",
                Map.of("MVN_DING_AGENTS", "off"),
                properties("ding.agents", "on"));

        assertEquals(AgentPolicy.ON, config.policyFor("codex"));
    }

    @Test
    void agentKeyWinsOverAllAgentsPolicyEvenFromAHigherSource() throws IOException {
        DingConfig config =
                load("ding.agents.codex=desktop-off", Map.of(), properties("ding.agents", "on"));

        assertEquals(AgentPolicy.DESKTOP_OFF, config.policyFor("codex"));
        assertEquals(AgentPolicy.ON, config.policyFor("claude-code"));
    }

    @Test
    void agentOverrideIsNotReadAsAnAgentPolicy() throws IOException {
        DingConfig config = load(
                "ding.agent=on",
                Map.of("MVN_DING_AGENT", "off"),
                properties("ding.agent", "on"));

        assertEquals(AgentPolicy.LONG_BUILDS, config.defaultAgentPolicy());
        assertEquals(Map.of(), config.agentPolicies());
    }

    @Test
    void invalidAllAgentsPolicyIsIgnored() throws IOException {
        DingConfig fallsThrough = load("ding.agents=on", Map.of("MVN_DING_AGENTS", "loud"), new Properties());
        DingConfig nothingValid = load("ding.agents=loud", Map.of(), new Properties());

        assertEquals(AgentPolicy.ON, fallsThrough.policyFor("codex"));
        assertEquals(AgentPolicy.LONG_BUILDS, nothingValid.policyFor("codex"));
    }

    @Test
    void longBuildThresholdIsReadFromEverySource() throws IOException {
        DingConfig file = load("ding.long-build-threshold=PT2M", Map.of(), new Properties());
        DingConfig environment = load(
                "ding.long-build-threshold=PT2M",
                Map.of("MVN_DING_LONG_BUILD_THRESHOLD", "PT3M"),
                new Properties());
        DingConfig commandLine = load(
                "ding.long-build-threshold=PT2M",
                Map.of("MVN_DING_LONG_BUILD_THRESHOLD", "PT3M"),
                properties("ding.long-build-threshold", "PT4M"));

        assertEquals(Duration.ofMinutes(2), file.longBuildThreshold());
        assertEquals(Duration.ofMinutes(3), environment.longBuildThreshold());
        assertEquals(Duration.ofMinutes(4), commandLine.longBuildThreshold());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1m", "PT0S", "PT-3S"})
    void unusableLongBuildThresholdKeepsOneMinute(String value) throws IOException {
        DingConfig config = load("ding.long-build-threshold=" + value, Map.of(), new Properties());

        assertEquals(Duration.ofMinutes(1), config.longBuildThreshold());
    }

    @Test
    void theNewPolicyAndTheOldOneCanBeConfigured() throws IOException {
        DingConfig config = load(
                "ding.agents=desktop-off\nding.agents.codex=long-builds", Map.of(), new Properties());

        assertEquals(AgentPolicy.LONG_BUILDS, config.policyFor("codex"));
        assertEquals(AgentPolicy.DESKTOP_OFF, config.policyFor("claude-code"));
    }

    @Test
    void commandHookSettingsAreReadFromEverySource() throws IOException {
        DingConfig file = load(
                "ding.command=from-file\nding.command.on=failure, slow\nding.command.after=PT2M",
                Map.of(),
                new Properties());
        DingConfig environment = load(
                "ding.command=from-file",
                Map.of(
                        "MVN_DING_COMMAND", "from-environment",
                        "MVN_DING_COMMAND_ON", "success",
                        "MVN_DING_COMMAND_AFTER", "PT3M"),
                new Properties());
        DingConfig commandLine = load(
                "ding.command=from-file",
                Map.of("MVN_DING_COMMAND", "from-environment"),
                properties("ding.command", "from-command-line"));

        assertEquals(
                new CommandHookNotifier.Settings(
                        Optional.of("from-file"),
                        Set.of(NotificationKind.FAILURE, NotificationKind.SLOW),
                        Optional.of(Duration.ofMinutes(2))),
                file.commandHook());
        assertEquals(
                new CommandHookNotifier.Settings(
                        Optional.of("from-environment"),
                        Set.of(NotificationKind.SUCCESS),
                        Optional.of(Duration.ofMinutes(3))),
                environment.commandHook());
        assertEquals(Optional.of("from-command-line"), commandLine.commandHook().command());
    }

    @ParameterizedTest
    @ValueSource(strings = {"falure", "success;failure", ",", "failure,,slow"})
    void unusableCommandOutcomesKeepAllThree(String value) throws IOException {
        DingConfig config = load("ding.command.on=" + value, Map.of(), new Properties());

        assertEquals(Set.of(NotificationKind.values()), config.commandHook().on());
    }

    @Test
    void malformedFileNeverFailsAndProducesDefaults() throws IOException {
        DingConfig config = load("ding.mode=off\nbroken=\\uZZZZ", Map.of(), new Properties());

        assertEquals(DingConfig.defaults(), config);
    }

    @Test
    void fileWithInvalidEncodingProducesDefaults() throws IOException {
        Path file = Files.write(directory.resolve("binary.properties"), new byte[] {(byte) 0xC3, (byte) 0x28});

        assertEquals(DingConfig.defaults(), load(file, absentUserFile(), Map.of(), new Properties()));
    }

    @Test
    void everySettingCanComeFromTheUserFile() throws IOException {
        DingConfig config = load(
                "",
                """
                ding.mode=on
                ding.sound=off
                ding.slow-build-threshold=PT5M
                ding.long-build-threshold=PT3M
                ding.detail=short
                ding.history=off
                ding.agents=off
                ding.agents.codex=long-builds
                ding.personality=dry
                ding.command=from-user
                ding.command.on=failure
                ding.command.after=PT2M
                """,
                Map.of(),
                new Properties());

        assertEquals(
                new DingConfig(
                        DingMode.ON,
                        false,
                        Optional.of(Duration.ofMinutes(5)),
                        Map.of("codex", AgentPolicy.LONG_BUILDS),
                        DingDetail.SHORT,
                        false,
                        AgentPolicy.OFF,
                        "dry",
                        Duration.ofMinutes(3),
                        new CommandHookNotifier.Settings(
                                Optional.of("from-user"),
                                Set.of(NotificationKind.FAILURE),
                                Optional.of(Duration.ofMinutes(2)))),
                config);
    }

    @Test
    void stringSettingIsResolvedFromTheHighestSourceThatHasIt() throws IOException {
        String project = "ding.command=from-project";
        String user = "ding.command=from-user";
        Map<String, String> environment = Map.of("MVN_DING_COMMAND", "from-environment");
        Properties commandLine = properties("ding.command", "from-command-line");

        assertEquals(
                Optional.of("from-command-line"),
                load(project, user, environment, commandLine).commandHook().command());
        assertEquals(
                Optional.of("from-environment"),
                load(project, user, environment, new Properties()).commandHook().command());
        assertEquals(
                Optional.of("from-project"),
                load(project, user, Map.of(), new Properties()).commandHook().command());
        assertEquals(
                Optional.of("from-user"),
                load("", user, Map.of(), new Properties()).commandHook().command());
        assertEquals(
                Optional.empty(), load("", "", Map.of(), new Properties()).commandHook().command());
    }

    @Test
    void durationSettingIsResolvedFromTheHighestSourceThatHasIt() throws IOException {
        String project = "ding.long-build-threshold=PT2M";
        String user = "ding.long-build-threshold=PT3M";
        Map<String, String> environment = Map.of("MVN_DING_LONG_BUILD_THRESHOLD", "PT4M");
        Properties commandLine = properties("ding.long-build-threshold", "PT5M");

        assertEquals(Duration.ofMinutes(5), load(project, user, environment, commandLine).longBuildThreshold());
        assertEquals(Duration.ofMinutes(4), load(project, user, environment, new Properties()).longBuildThreshold());
        assertEquals(Duration.ofMinutes(2), load(project, user, Map.of(), new Properties()).longBuildThreshold());
        assertEquals(Duration.ofMinutes(3), load("", user, Map.of(), new Properties()).longBuildThreshold());
        assertEquals(Duration.ofMinutes(1), load("", "", Map.of(), new Properties()).longBuildThreshold());
    }

    @Test
    void agentPolicyIsResolvedFromTheHighestSourceThatHasIt() throws IOException {
        String project = "ding.agents.claude-code=off";
        String user = "ding.agents.claude-code=on";
        Map<String, String> environment = Map.of("MVN_DING_AGENTS_CLAUDE_CODE", "desktop-off");
        Properties commandLine = properties("ding.agents.claude-code", "on");

        assertEquals(AgentPolicy.ON, load(project, user, environment, commandLine).policyFor("claude-code"));
        assertEquals(
                AgentPolicy.DESKTOP_OFF,
                load(project, user, environment, new Properties()).policyFor("claude-code"));
        assertEquals(AgentPolicy.OFF, load(project, user, Map.of(), new Properties()).policyFor("claude-code"));
        assertEquals(AgentPolicy.ON, load("", user, Map.of(), new Properties()).policyFor("claude-code"));
        assertEquals(AgentPolicy.LONG_BUILDS, load("", "", Map.of(), new Properties()).policyFor("claude-code"));
    }

    @Test
    void invalidValuesFallThroughToTheUserFile() throws IOException {
        DingConfig config = load(
                """
                ding.mode=loud
                ding.long-build-threshold=soon
                ding.command.on=falure
                ding.agents.codex=maybe
                """,
                """
                ding.mode=off
                ding.long-build-threshold=PT3M
                ding.command.on=slow
                ding.agents.codex=off
                """,
                Map.of("MVN_DING_AGENTS_CODEX", "perhaps"),
                properties("ding.agents.codex", " "));

        assertEquals(DingMode.OFF, config.mode());
        assertEquals(Duration.ofMinutes(3), config.longBuildThreshold());
        assertEquals(Set.of(NotificationKind.SLOW), config.commandHook().on());
        assertEquals(AgentPolicy.OFF, config.policyFor("codex"));
    }

    @Test
    void invalidValuesInTheUserFileAreIgnored() throws IOException {
        DingConfig config = load(
                "",
                """
                ding.mode=loud
                ding.long-build-threshold=PT0S
                ding.agents=loud
                ding.agents.codex=maybe
                """,
                Map.of(),
                new Properties());

        assertEquals(DingConfig.defaults(), config);
    }

    @Test
    void theRunningAgentCanBeConfiguredByItsVariableAlone() throws IOException {
        Map<String, String> environment = Map.of("MVN_DING_AGENTS_MY_BOT_V2", "off");

        DingConfig config = loadFor("my-bot.v2", environment);

        assertEquals(Map.of("my-bot.v2", AgentPolicy.OFF), config.agentPolicies());
        assertEquals(AgentPolicy.OFF, loadFor("my_bot_v2", environment).policyFor("my_bot_v2"));
    }

    @Test
    void agentVariablesAndTheAllAgentsVariableDoNotMix() throws IOException {
        DingConfig config = loadFor("codex", Map.of("MVN_DING_AGENTS", "on", "MVN_DING_AGENTS_CODEX", "off"));

        assertEquals(AgentPolicy.ON, config.defaultAgentPolicy());
        assertEquals(Map.of("codex", AgentPolicy.OFF), config.agentPolicies());
    }

    @Test
    void agentKeyInTheUserFileWinsOverAllAgentsPolicyFromAHigherSource() throws IOException {
        DingConfig config = load("ding.agents=on", "ding.agents.codex=off", Map.of(), new Properties());

        assertEquals(AgentPolicy.OFF, config.policyFor("codex"));
        assertEquals(AgentPolicy.ON, config.policyFor("cursor"));
    }

    @Test
    void unreadableUserFileLeavesTheOtherSourcesInPlace() throws IOException {
        DingConfig malformed = load("ding.sound=off", "ding.mode=off\nbroken=\\uZZZZ", Map.of(), new Properties());
        Path project = Files.writeString(directory.resolve("ding.properties"), "ding.sound=off");

        DingConfig folder = load(project, directory, Map.of(), new Properties());

        assertEquals(DingMode.AUTO, malformed.mode());
        assertFalse(malformed.sound());
        assertFalse(folder.sound());
    }

    private DingConfig load(String content, Map<String, String> environment, Properties userProperties)
            throws IOException {
        Path file = Files.writeString(directory.resolve("ding.properties"), content, StandardCharsets.UTF_8);
        return load(file, absentUserFile(), environment, userProperties);
    }

    private DingConfig load(String project, String user, Map<String, String> environment, Properties userProperties)
            throws IOException {
        Path projectFile = Files.writeString(directory.resolve("ding.properties"), project, StandardCharsets.UTF_8);
        Path userFile = Files.writeString(directory.resolve("user.properties"), user, StandardCharsets.UTF_8);
        return load(projectFile, userFile, environment, userProperties);
    }

    private DingConfig loadFor(String agent, Map<String, String> environment) {
        return DingConfigLoader.load(
                directory.resolve("absent.properties"),
                absentUserFile(),
                environment,
                new Properties(),
                Optional.of(agent));
    }

    private static DingConfig load(
            Path projectFile, Path userFile, Map<String, String> environment, Properties userProperties) {
        return DingConfigLoader.load(projectFile, userFile, environment, userProperties, Optional.empty());
    }

    private Path absentUserFile() {
        return directory.resolve("absent-user.properties");
    }

    private static Properties properties(String key, String value) {
        Properties properties = new Properties();
        properties.setProperty(key, value);
        return properties;
    }
}
