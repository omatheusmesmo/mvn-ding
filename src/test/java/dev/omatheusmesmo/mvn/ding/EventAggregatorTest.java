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
        assertEquals(Optional.of(new ModuleTiming("api", Duration.ofSeconds(8))), summary.slowestModule());
        assertFalse(summary.slow());
    }

    @Test
    void attributesAModuleFailureToTheFailingTestGoal() {
        EventAggregator aggregator = aggregator(Optional.empty());
        aggregator.moduleStarted("g:core");
        aggregator.mojoFinished("g:core", "core", "surefire:test", true, true, Optional.empty());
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
        assertTrue(summary.slowestModule().isEmpty());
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
            aggregator.mojoFinished(name, name, "compiler:compile", false, true, Optional.empty());
            aggregator.moduleFailed(name, name, Optional.empty());
        });

        BuildSummary summary = aggregator.summarize(true, Optional.empty());

        assertEquals(500, summary.failedModuleCount());
        assertEquals(500, summary.mojoCount());
        assertEquals(EventAggregator.MAX_FAILURES, summary.failures().size());
        assertEquals(EventAggregator.MAX_RECENT_MOJOS, summary.recentMojos().size());
        assertEquals("module-499", Lists.last(summary.recentMojos()).module());
    }

    @Test
    void countsEveryEventFromParallelModules() throws InterruptedException {
        EventAggregator aggregator = aggregator(Optional.empty());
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
        assertEquals(400, summary.mojoCount());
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
        aggregator.mojoFinished("core", "core", "compiler:compile", false, true, Optional.of("from the goal"));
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

    private void build(EventAggregator aggregator, String name, int seconds) {
        aggregator.moduleStarted(name);
        now.addAndGet(Duration.ofSeconds(seconds).toNanos());
        aggregator.moduleSucceeded(name, name);
    }
}
