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
        String personality,
        Duration longBuildThreshold,
        CommandHookNotifier.Settings commandHook) {

    public DingConfig {
        agentPolicies = Map.copyOf(agentPolicies);
    }

    public static DingConfig defaults() {
        return new DingConfig(DingMode.AUTO, true, Optional.empty(), Map.of(), DingDetail.FULL, true,
                AgentPolicy.LONG_BUILDS, Personality.CLASSIC, Duration.ofMinutes(1),
                CommandHookNotifier.Settings.NONE);
    }

    public AgentPolicy policyFor(String agent) {
        return agentPolicies.getOrDefault(agent, defaultAgentPolicy);
    }
}
