package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DeliveryPlanTest {

    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {
        "AUTO, none,        true,  true,  true,  true",
        "AUTO, claude-code, true,  false, true,  false",
        "AUTO, unknown,     true,  false, true,  false",
        "AUTO, opencode,    true,  true,  true,  true",
        "AUTO, codex,       true,  false, false, false",
        "ON,   codex,       true,  true,  true,  true",
        "ON,   none,        false, true,  true,  false",
        "OFF,  none,        true,  false, false, false",
        "OFF,  opencode,    true,  false, false, false"
    })
    void resolvesWhatIsDelivered(
            DingMode mode, String agent, boolean soundSetting,
            boolean desktop, boolean terminal, boolean sound) {
        DingConfig config = new DingConfig(
                mode, soundSetting, Optional.empty(), Map.of("opencode", AgentPolicy.ON, "codex", AgentPolicy.OFF),
                DingDetail.FULL, true, AgentPolicy.DESKTOP_OFF, "classic", Duration.ofMinutes(1),
                CommandHookNotifier.Settings.NONE);

        assertEquals(new DeliveryPlan(desktop, terminal, sound),
                DeliveryPlan.of(config, Optional.ofNullable(agent)));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {
        "AUTO, ON,  claude-code, true,  true,  true",
        "AUTO, ON,  goose,       true,  true,  true",
        "AUTO, ON,  my-harness,  true,  true,  true",
        "AUTO, ON,  unknown,     true,  true,  true",
        "AUTO, ON,  codex,       false, true,  false",
        "AUTO, OFF, claude-code, false, false, false",
        "AUTO, OFF, my-harness,  false, false, false",
        "AUTO, OFF, unknown,     false, false, false",
        "AUTO, OFF, opencode,    true,  true,  true",
        "AUTO, OFF, none,        true,  true,  true",
        "ON,   OFF, claude-code, true,  true,  true",
        "OFF,  ON,  claude-code, false, false, false"
    })
    void defaultAgentPolicyAppliesToAgentsWithoutTheirOwn(
            DingMode mode, AgentPolicy defaultPolicy, String agent,
            boolean desktop, boolean terminal, boolean sound) {
        DingConfig config = new DingConfig(
                mode, true, Optional.empty(), Map.of("opencode", AgentPolicy.ON, "codex", AgentPolicy.DESKTOP_OFF),
                DingDetail.FULL, true, defaultPolicy, "classic", Duration.ofMinutes(1),
                CommandHookNotifier.Settings.NONE);

        assertEquals(new DeliveryPlan(desktop, terminal, sound),
                DeliveryPlan.of(config, Optional.ofNullable(agent)));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {
        "AUTO, LONG_BUILDS, claude-code, SUCCESS, 59,  false, false",
        "AUTO, LONG_BUILDS, claude-code, SUCCESS, 60,  true,  false",
        "AUTO, LONG_BUILDS, claude-code, FAILURE, 59,  false, true",
        "AUTO, LONG_BUILDS, claude-code, FAILURE, 61,  true,  true",
        "AUTO, LONG_BUILDS, unknown,     SUCCESS, 61,  true,  false",
        "AUTO, LONG_BUILDS, none,        SUCCESS, 1,   true,  false",
        "AUTO, ON,          claude-code, SUCCESS, 1,   true,  false",
        "AUTO, DESKTOP_OFF, claude-code, SUCCESS, 600, false, false",
        "AUTO, DESKTOP_OFF, claude-code, FAILURE, 600, false, true",
        "AUTO, OFF,         claude-code, FAILURE, 600, false, false",
        "ON,   LONG_BUILDS, claude-code, SUCCESS, 1,   true,  false",
        "OFF,  LONG_BUILDS, claude-code, FAILURE, 600, false, false"
    })
    void longBuildsPolicyDecidesTheDesktopFromTheBuildDuration(
            DingMode mode, AgentPolicy policy, String agent, Outcome outcome, long seconds,
            boolean desktop, boolean line) {
        DingConfig config = new DingConfig(
                mode, true, Optional.empty(), Map.of(), DingDetail.FULL, true, policy, "classic",
                Duration.ofMinutes(1),
                CommandHookNotifier.Settings.NONE);
        BuildSummary summary = new BuildSummary(
                "shop", outcome, Duration.ofSeconds(seconds), Optional.empty(), 1, 1,
                outcome == Outcome.FAILURE ? 1 : 0, 0, List.of(), Optional.empty(), List.of(), List.of());

        DeliveryPlan plan = DeliveryPlan.of(config, Optional.ofNullable(agent));

        assertEquals(desktop, plan.desktopFor(summary.duration()));
        assertEquals(line, plan.terminal()
                && new MessageFormatter(StandardCharsets.UTF_8).terminalLine(summary).isPresent());
    }
}
