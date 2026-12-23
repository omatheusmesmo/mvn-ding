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
        Optional<ModuleTiming> slowestModule,
        long mojoCount,
        List<MojoRecord> recentMojos) {

    public BuildSummary {
        failures = List.copyOf(failures);
        recentMojos = List.copyOf(recentMojos);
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
