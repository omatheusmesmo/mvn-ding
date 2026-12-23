package dev.omatheusmesmo.mvn.ding;

import java.time.Duration;

/** Total time spent in one plugin goal across modules. Parallel builds can make it longer than the build. */
public record GoalTiming(String goal, Duration duration) {
}
