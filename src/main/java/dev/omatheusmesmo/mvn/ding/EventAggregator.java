package dev.omatheusmesmo.mvn.ding;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongSupplier;

/** In-memory view of a build. Memory stays bounded and every method is safe for parallel reactor builds. */
public final class EventAggregator {

    static final int MAX_FAILURES = 20;
    static final int LISTED_SLOWEST = 3;
    static final int MAX_GOALS = 200;

    private final LongSupplier nanoTime;
    private final Optional<Duration> slowThreshold;
    private final long startedAt;

    private final Map<String, Long> runningModules = new HashMap<>();
    private final Map<String, FailedGoal> failedGoals = new HashMap<>();
    private final Set<String> builtModules = new HashSet<>();
    private final Set<String> failedModules = new HashSet<>();
    private final Set<String> skippedModules = new HashSet<>();
    private final List<ModuleFailure> failures = new ArrayList<>();
    private final Map<String, Long> runningMojos = new HashMap<>();
    private final Map<String, Duration> goalTotals = new HashMap<>();
    private final List<ModuleTiming> slowestModules = new ArrayList<>();
    private final Set<String> testedBuildDirectories = new LinkedHashSet<>();

    private String project;
    private Optional<String> firstFailureCause = Optional.empty();
    private int reactorSize;

    public EventAggregator(LongSupplier nanoTime, Optional<Duration> slowThreshold, String project) {
        this.project = project;
        this.nanoTime = nanoTime;
        this.slowThreshold = slowThreshold;
        this.startedAt = nanoTime.getAsLong();
    }

    /** Replaces the name given at construction, once Maven has read the top level project. */
    public synchronized void project(String name) {
        project = name;
    }

    public synchronized void reactorSize(int size) {
        reactorSize = size;
    }

    public synchronized void moduleStarted(String key) {
        runningModules.put(key, nanoTime.getAsLong());
    }

    public synchronized void moduleSucceeded(String key, String name) {
        finishModule(key, name);
        builtModules.add(key);
        failedGoals.remove(key);
    }

    public synchronized void moduleFailed(String key, String name, Optional<String> cause) {
        finishModule(key, name);
        FailedGoal failed = failedGoals.remove(key);
        if (failedModules.isEmpty()) {
            firstFailureCause = Optional.ofNullable(failed).flatMap(FailedGoal::cause).or(() -> cause);
        }
        builtModules.remove(key);
        failedModules.add(key);
        if (failures.size() < MAX_FAILURES) {
            failures.add(new ModuleFailure(
                    name, Optional.ofNullable(failed).map(FailedGoal::goal), failed != null && failed.test()));
        }
    }

    public synchronized void moduleSkipped(String key) {
        skippedModules.add(key);
    }

    /** The execution must identify one mojo run, so that runs in parallel modules do not share a start time. */
    public synchronized void mojoStarted(String execution) {
        runningMojos.put(execution, nanoTime.getAsLong());
    }

    public synchronized void mojoFinished(
            String key, String execution, String goal, boolean test, boolean failed, Optional<String> cause) {
        timeGoal(execution, goal);
        if (failed) {
            failedGoals.put(key, new FailedGoal(goal, test, cause));
        }
    }

    /** Records the build directory of a module that ran tests, so that its reports can be read once the build ends. */
    public synchronized void testsRan(String buildDirectory) {
        testedBuildDirectories.add(buildDirectory);
    }

    public synchronized List<String> testedBuildDirectories() {
        return List.copyOf(testedBuildDirectories);
    }

    /** The session cause is used only when no module reported a failure. */
    public synchronized BuildSummary summarize(boolean sessionFailed, Optional<String> sessionCause) {
        Duration duration = elapsedSince(startedAt);
        int built = builtModules.size();
        int failed = failedModules.size();
        int size = Math.max(reactorSize, built + failed);
        return new BuildSummary(
                project,
                sessionFailed || failed > 0 ? Outcome.FAILURE : Outcome.SUCCESS,
                duration,
                slowThreshold.filter(threshold -> duration.compareTo(threshold) > 0),
                size,
                built,
                failed,
                skippedCount(size),
                failures,
                failed > 0 ? firstFailureCause : sessionCause,
                slowestModules,
                slowestGoals());
    }

    /** A halted reactor stops without a skip event for the remaining modules, so those are counted by difference. */
    private int skippedCount(int size) {
        Set<String> reported = new HashSet<>(skippedModules);
        reported.removeAll(builtModules);
        reported.removeAll(failedModules);
        int unreached = failedModules.isEmpty() ? 0 : size - builtModules.size() - failedModules.size();
        return Math.max(reported.size(), unreached);
    }

    private void finishModule(String key, String name) {
        Long started = runningModules.remove(key);
        if (started == null) {
            return;
        }
        slowestModules.add(new ModuleTiming(name, elapsedSince(started)));
        slowestModules.sort(Comparator.comparing(ModuleTiming::duration)
                .reversed()
                .thenComparing(ModuleTiming::module));
        if (slowestModules.size() > LISTED_SLOWEST) {
            slowestModules.remove(LISTED_SLOWEST);
        }
    }

    private void timeGoal(String execution, String goal) {
        Long started = runningMojos.remove(execution);
        if (started != null && (goalTotals.containsKey(goal) || goalTotals.size() < MAX_GOALS)) {
            goalTotals.merge(goal, elapsedSince(started), Duration::plus);
        }
    }

    private List<GoalTiming> slowestGoals() {
        return goalTotals.entrySet().stream()
                .map(total -> new GoalTiming(total.getKey(), total.getValue()))
                .sorted(Comparator.comparing(GoalTiming::duration).reversed().thenComparing(GoalTiming::goal))
                .limit(LISTED_SLOWEST)
                .toList();
    }

    private Duration elapsedSince(long start) {
        return Duration.ofNanos(nanoTime.getAsLong() - start);
    }

    private record FailedGoal(String goal, boolean test, Optional<String> cause) {
    }
}
