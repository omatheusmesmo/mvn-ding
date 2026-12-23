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
                DingDetail.FULL, true);

        assertEquals(new DeliveryPlan(desktop, terminal, sound),
                DeliveryPlan.of(config, Optional.ofNullable(agent)));
    }
}
