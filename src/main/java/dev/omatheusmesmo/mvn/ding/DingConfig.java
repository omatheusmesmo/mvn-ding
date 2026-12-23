package dev.omatheusmesmo.mvn.ding;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

public record DingConfig(
        DingMode mode,
        boolean sound,
        Optional<Duration> slowBuildThreshold,
        Map<String, AgentPolicy> agentPolicies,
        DingDetail detail,
        boolean history,
        AgentPolicy defaultAgentPolicy,
        String personality) {

    public DingConfig {
        agentPolicies = Map.copyOf(agentPolicies);
    }

    public static DingConfig defaults() {
        return new DingConfig(DingMode.AUTO, true, Optional.empty(), Map.of(), DingDetail.FULL, true,
                AgentPolicy.DESKTOP_OFF, Personality.CLASSIC);
    }

    public AgentPolicy policyFor(String agent) {
        return agentPolicies.getOrDefault(agent, defaultAgentPolicy);
    }
}
