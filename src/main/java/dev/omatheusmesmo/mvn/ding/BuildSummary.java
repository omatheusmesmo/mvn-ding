package dev.omatheusmesmo.mvn.ding;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

public record BuildSummary(
        String project,
        Outcome outcome,
        Duration duration,
        Optional<Duration> exceededThreshold,
        int reactorSize,
        int builtModuleCount,
        int failedModuleCount,
        int skippedModuleCount,
        List<ModuleFailure> failures,
        Optional<String> cause,
        List<ModuleTiming> slowestModules,
        List<GoalTiming> slowestGoals) {

    public BuildSummary {
        failures = List.copyOf(failures);
        slowestModules = List.copyOf(slowestModules);
        slowestGoals = List.copyOf(slowestGoals);
    }

    public boolean slow() {
        return exceededThreshold.isPresent();
    }

    public NotificationKind kind() {
        if (outcome == Outcome.FAILURE) {
            return NotificationKind.FAILURE;
        }
        return slow() ? NotificationKind.SLOW : NotificationKind.SUCCESS;
    }
}
