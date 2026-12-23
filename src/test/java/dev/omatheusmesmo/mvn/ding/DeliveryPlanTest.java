package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
                DingDetail.FULL, true, AgentPolicy.DESKTOP_OFF, "classic");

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
                DingDetail.FULL, true, defaultPolicy, "classic");

        assertEquals(new DeliveryPlan(desktop, terminal, sound),
                DeliveryPlan.of(config, Optional.ofNullable(agent)));
    }
}
