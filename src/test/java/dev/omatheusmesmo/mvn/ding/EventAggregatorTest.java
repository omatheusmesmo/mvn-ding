package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class EventAggregatorTest {

    private final AtomicLong now = new AtomicLong();

    @Test
    void summarizesASuccessfulBuildWithItsSlowestModule() {
        EventAggregator aggregator = aggregator(Optional.empty());
        aggregator.reactorSize(2);
        build(aggregator, "core", 3);
        build(aggregator, "api", 8);

        BuildSummary summary = aggregator.summarize(false, Optional.empty());

        assertEquals(Outcome.SUCCESS, summary.outcome());
        assertEquals(Duration.ofSeconds(11), summary.duration());
        assertEquals(2, summary.reactorSize());
        assertEquals(
                List.of(
                        new ModuleTiming("api", Duration.ofSeconds(8)),
                        new ModuleTiming("core", Duration.ofSeconds(3))),
                summary.slowestModules());
        assertFalse(summary.slow());
    }

    @Test
    void attributesAModuleFailureToTheFailingTestGoal() {
        EventAggregator aggregator = aggregator(Optional.empty());
        aggregator.moduleStarted("g:core");
        aggregator.mojoFinished("g:core", "core:test", "surefire:test", true, true, Optional.empty());
        aggregator.moduleFailed("g:core", "core", Optional.empty());

        BuildSummary summary = aggregator.summarize(true, Optional.empty());

        assertEquals(Outcome.FAILURE, summary.outcome());
        assertEquals(List.of(new ModuleFailure("core", Optional.of("surefire:test"), true)), summary.failures());
    }

    @Test
    void sessionFailureWithoutAnyModuleIsStillAFailure() {
        BuildSummary summary = aggregator(Optional.empty()).summarize(true, Optional.empty());

        assertEquals(Outcome.FAILURE, summary.outcome());
        assertEquals(0, summary.reactorSize());
        assertTrue(summary.slowestModules().isEmpty());
    }

    @Test
    void flagsOnlyBuildsLongerThanTheThreshold() {
        EventAggregator exact = aggregator(Optional.of(Duration.ofSeconds(5)));
        build(exact, "core", 5);
        boolean atThreshold = exact.summarize(false, Optional.empty()).slow();

        EventAggregator over = aggregator(Optional.of(Duration.ofSeconds(5)));
        build(over, "core", 6);

        assertFalse(atThreshold);
        assertTrue(over.summarize(false, Optional.empty()).slow());
    }

    @Test
    void memoryStaysBoundedInALargeReactor() {
        EventAggregator aggregator = aggregator(Optional.empty());
        IntStream.range(0, 500).forEach(index -> {
            String name = "module-" + index;
            aggregator.moduleStarted(name);
            aggregator.mojoStarted(name);
            now.addAndGet(Duration.ofSeconds(index).toNanos());
            aggregator.mojoFinished(name, name, "plugin:goal-" + index, false, true, Optional.empty());
            aggregator.moduleFailed(name, name, Optional.empty());
        });

        BuildSummary summary = aggregator.summarize(true, Optional.empty());

        assertEquals(500, summary.failedModuleCount());
        assertEquals(EventAggregator.MAX_FAILURES, summary.failures().size());
        assertEquals(
                List.of("module-499", "module-498", "module-497"),
                summary.slowestModules().stream().map(ModuleTiming::module).toList());
        assertEquals(
                List.of("plugin:goal-199", "plugin:goal-198", "plugin:goal-197"),
                summary.slowestGoals().stream().map(GoalTiming::goal).toList());
    }

    @Test
    void timesOverlappingGoalsSeparatelyAndAddsThemUpAcrossModules() {
        EventAggregator aggregator = aggregator(Optional.empty());
        aggregator.mojoStarted("core:test");
        advance(2);
        aggregator.mojoStarted("api:test");
        advance(3);
        aggregator.mojoFinished("core", "core:test", "surefire:test", true, false, Optional.empty());
        aggregator.mojoStarted("core:jar");
        advance(1);
        aggregator.mojoFinished("api", "api:test", "surefire:test", true, false, Optional.empty());
        aggregator.mojoFinished("core", "core:jar", "jar:jar", false, false, Optional.empty());

        BuildSummary summary = aggregator.summarize(false, Optional.empty());

        assertEquals(
                List.of(
                        new GoalTiming("surefire:test", Duration.ofSeconds(9)),
                        new GoalTiming("jar:jar", Duration.ofSeconds(1))),
                summary.slowestGoals());
    }

    @Test
    void anEndWithoutAStartIsNotTimed() {
        EventAggregator aggregator = aggregator(Optional.empty());
        advance(5);
        aggregator.mojoFinished("core", "core:jar", "jar:jar", false, false, Optional.empty());

        assertTrue(aggregator.summarize(false, Optional.empty()).slowestGoals().isEmpty());
    }

    @Test
    void timesEveryGoalOfParallelModules() throws InterruptedException {
        AtomicLong ticks = new AtomicLong();
        EventAggregator aggregator = new EventAggregator(ticks::get, Optional.empty(), "shop");
        IntStream.range(0, 400).forEach(index -> aggregator.mojoStarted("module-" + index));
        ticks.set(Duration.ofSeconds(1).toNanos());
        ExecutorService threads = Executors.newFixedThreadPool(8);
        IntStream.range(0, 400).forEach(index -> threads.execute(() -> {
            String name = "module-" + index;
            aggregator.moduleStarted(name);
            aggregator.mojoFinished(name, name, "compiler:compile", false, false, Optional.empty());
            aggregator.moduleSucceeded(name, name);
        }));
        threads.shutdown();
        assertTrue(threads.awaitTermination(30, TimeUnit.SECONDS));

        BuildSummary summary = aggregator.summarize(false, Optional.empty());

        assertEquals(400, summary.reactorSize());
        assertEquals(
                List.of(new GoalTiming("compiler:compile", Duration.ofSeconds(400))), summary.slowestGoals());
    }

    @Test
    void countsModulesAHaltedReactorNeverReachedAsSkippedAndNotAsBuilt() {
        EventAggregator aggregator = aggregator(Optional.empty());
        aggregator.reactorSize(5);
        build(aggregator, "parent", 1);
        aggregator.moduleFailed("core", "core", Optional.of("boom"));

        BuildSummary summary = aggregator.summarize(true, Optional.empty());

        assertEquals(5, summary.reactorSize());
        assertEquals(1, summary.builtModuleCount());
        assertEquals(1, summary.failedModuleCount());
        assertEquals(3, summary.skippedModuleCount());
    }

    @Test
    void countsReportedSkipsOnceWhenTheRestOfTheReactorKeepsBuilding() {
        EventAggregator aggregator = aggregator(Optional.empty());
        aggregator.reactorSize(4);
        aggregator.moduleFailed("core", "core", Optional.empty());
        aggregator.moduleSkipped("api");
        aggregator.moduleSkipped("api");
        build(aggregator, "docs", 1);
        aggregator.moduleSkipped("web");

        BuildSummary summary = aggregator.summarize(true, Optional.empty());

        assertEquals(1, summary.builtModuleCount());
        assertEquals(2, summary.skippedModuleCount());
    }

    @Test
    void aFailureOutsideAnyModuleSkipsNothingAndKeepsTheSessionCause() {
        EventAggregator aggregator = aggregator(Optional.empty());
        aggregator.reactorSize(3);

        BuildSummary summary = aggregator.summarize(true, Optional.of("cycle"));

        assertEquals(0, summary.skippedModuleCount());
        assertEquals(Optional.of("cycle"), summary.cause());
    }

    @Test
    void theCauseBelongsToTheFirstFailingModuleAndPrefersItsGoal() {
        EventAggregator aggregator = aggregator(Optional.empty());
        aggregator.mojoFinished("core", "core:compile", "compiler:compile", false, true, Optional.of("from the goal"));
        aggregator.moduleFailed("core", "core", Optional.of("from the module"));
        aggregator.moduleFailed("api", "api", Optional.of("second module"));

        assertEquals(Optional.of("from the goal"), aggregator.summarize(true, Optional.of("session")).cause());
    }

    @Test
    void aSilentFirstFailureDoesNotBorrowTheCauseOfAnotherModule() {
        EventAggregator aggregator = aggregator(Optional.empty());
        aggregator.moduleFailed("core", "core", Optional.empty());
        aggregator.moduleFailed("api", "api", Optional.of("second module"));

        assertEquals(Optional.empty(), aggregator.summarize(true, Optional.of("session")).cause());
    }

    private EventAggregator aggregator(Optional<Duration> threshold) {
        return new EventAggregator(now::get, threshold, "shop");
    }

    private void advance(int seconds) {
        now.addAndGet(Duration.ofSeconds(seconds).toNanos());
    }

    private void build(EventAggregator aggregator, String name, int seconds) {
        aggregator.moduleStarted(name);
        now.addAndGet(Duration.ofSeconds(seconds).toNanos());
        aggregator.moduleSucceeded(name, name);
    }
}
