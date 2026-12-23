package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MessageFormatterTest {

    private final MessageFormatter formatter = new MessageFormatter(StandardCharsets.UTF_8);

    @Test
    void successNamesTheProjectAndPrintsNothing() {
        BuildSummary summary = summary(Outcome.SUCCESS, null, 3, 0, List.of(), slowest("api", 4200));

        Notification notification = formatter.notification(summary);

        assertEquals(NotificationKind.SUCCESS, notification.kind());
        assertEquals("\u2705 shop \u00B7 Build succeeded", notification.title());
        assertEquals("12.5s \u00B7 3 modules \u00B7 slowest: api (4.2s)", notification.body());
        assertTrue(formatter.terminalLine(summary).isEmpty());
    }

    @Test
    void aSingleModuleBuildDoesNotRepeatItself() {
        BuildSummary summary = summary(Outcome.SUCCESS, null, 1, 0, List.of(), slowest("shop", 12000));

        assertEquals("12.5s", formatter.notification(summary).body());
    }

    @Test
    void failureLeadsWithWhatFailedAndPrintsOneTerminalLine() {
        BuildSummary summary = summary(Outcome.FAILURE, null, 3, 3,
                List.of(
                        new ModuleFailure("core", Optional.of("surefire:test"), true),
                        new ModuleFailure("api", Optional.of("compiler:compile"), false),
                        new ModuleFailure("web", Optional.empty(), false)),
                List.of());

        Notification notification = formatter.notification(summary);

        assertEquals("\u274C shop \u00B7 Build failed", notification.title());
        assertEquals(
                "core: tests failed (surefire:test)\napi: compilation failed (compiler:compile)\nweb: failed\n"
                        + "after 12.5s \u00B7 3 modules",
                notification.body());
        assertEquals(
                "[mvn-ding] shop: build failed after 12.5s: core (tests, surefire:test), api (compiler:compile), web"
                        + "; resume: -rf :core",
                formatter.terminalLine(summary).orElseThrow());
    }

    @Test
    void longFailureListsAreShortened() {
        List<ModuleFailure> failures = IntStream.range(0, 20)
                .mapToObj(index -> new ModuleFailure("m" + index, Optional.empty(), false))
                .toList();
        BuildSummary summary = summary(Outcome.FAILURE, null, 40, 25, failures, List.of());

        String line = formatter.terminalLine(summary).orElseThrow();

        assertTrue(line.endsWith(": m0, m1, m2 and 22 more; resume: -rf :m0"), line);
        assertTrue(formatter.notification(summary).body().contains("m2: failed\nand 22 more\nafter"));
    }

    @Test
    void slowSuccessShowsTheTimeAgainstTheLimit() {
        BuildSummary summary =
                summary(Outcome.SUCCESS, Duration.ofSeconds(10), 2, 0, List.of(), slowest("api", 9000));

        Notification notification = formatter.notification(summary);

        assertEquals(NotificationKind.SLOW, notification.kind());
        assertEquals("\uD83D\uDC22 shop \u00B7 Slow build", notification.title());
        assertEquals("12.5s (limit 10.0s) \u00B7 2 modules \u00B7 slowest: api (9.0s)", notification.body());
        assertEquals(
                "[mvn-ding] shop: build succeeded but was slow after 12.5s (limit 10.0s); slowest modules: api 9.0s",
                formatter.terminalLine(summary).orElseThrow());
    }

    @Test
    void aSlowBuildListsModulesThenGoalsAndThePopupKeepsOneOfEach() {
        BuildSummary summary = timed(2,
                List.of(timing("api", 9000), timing("web", 2100)),
                List.of(goal("surefire:test", 8200), goal("compiler:compile", 1400)));

        assertEquals(
                "[mvn-ding] shop: build succeeded but was slow after 12.5s (limit 10.0s)"
                        + "; slowest modules: api 9.0s, web 2.1s"
                        + "; slowest goals: surefire:test 8.2s, compiler:compile 1.4s",
                formatter.terminalLine(summary).orElseThrow());
        assertEquals(
                "12.5s (limit 10.0s) \u00B7 2 modules \u00B7 slowest: api (9.0s), surefire:test (8.2s)",
                formatter.notification(summary).body());
    }

    @Test
    void aSlowSingleModuleBuildNamesOnlyGoals() {
        BuildSummary summary = timed(1, List.of(timing("shop", 12000)), List.of(goal("surefire:test", 8200)));

        assertEquals(
                "[mvn-ding] shop: build succeeded but was slow after 12.5s (limit 10.0s)"
                        + "; slowest goals: surefire:test 8.2s",
                formatter.terminalLine(summary).orElseThrow());
        assertEquals(
                "12.5s (limit 10.0s) \u00B7 slowest: surefire:test (8.2s)", formatter.notification(summary).body());
    }

    @Test
    void failureOutranksSlowness() {
        BuildSummary summary = summary(Outcome.FAILURE, Duration.ofSeconds(10), 1, 0, List.of(), List.of());

        assertEquals(NotificationKind.FAILURE, formatter.notification(summary).kind());
        assertEquals("after 12.5s", formatter.notification(summary).body());
        assertEquals("[mvn-ding] shop: build failed after 12.5s", formatter.terminalLine(summary).orElseThrow());
    }

    @Test
    void anActionableFailureLineListsSkippedResumeAndCauseInThatOrder() {
        BuildSummary summary = failed(3, 1,
                List.of(new ModuleFailure("core", Optional.of("surefire:test"), true)),
                Optional.of("There are test failures."));

        assertEquals(
                "[mvn-ding] shop: build failed after 12.5s: core (tests, surefire:test); skipped: 1; "
                        + "resume: -rf :core; cause: \"There are test failures.\"",
                formatter.terminalLine(summary).orElseThrow());
        assertEquals("core: tests failed (surefire:test)\nafter 12.5s \u00B7 3 modules (1 skipped)",
                formatter.notification(summary).body());
    }

    @Test
    void aSingleModuleFailureOffersNoResumeHint() {
        BuildSummary summary = failed(1, 0,
                List.of(new ModuleFailure("shop", Optional.of("compiler:compile"), false)), Optional.of("boom"));

        assertEquals(
                "[mvn-ding] shop: build failed after 12.5s: shop (compiler:compile); cause: \"boom\"",
                formatter.terminalLine(summary).orElseThrow());
    }

    @Test
    void aFailureBeforeAnyModuleReportsOnlyTheCause() {
        BuildSummary summary = failed(0, 0, List.of(), Optional.of("Non-parseable POM"));

        assertEquals(
                "[mvn-ding] shop: build failed after 12.5s; cause: \"Non-parseable POM\"",
                formatter.terminalLine(summary).orElseThrow());
    }

    @Test
    void theFullBodyCountsModulesByOutcomeAndAddsTheFactsThatFit() {
        BuildSummary summary = failed(4, 2,
                List.of(new ModuleFailure("core", Optional.of("surefire:test"), true)), Optional.empty());

        Notification notification = formatter.notification(summary, facts("verify", "claude-code", null));

        assertEquals(
                "core: tests failed (surefire:test)\nafter 12.5s \u00B7 1 built, 1 failed, 2 skipped\n"
                        + "verify \u00B7 started by claude-code",
                notification.body());
    }

    @Test
    void theLeastImportantFactsAreDroppedFirst() {
        BuildSummary summary = failed(3, 0,
                List.of(new ModuleFailure("core", Optional.empty(), false)), Optional.empty());

        String body = formatter.notification(
                        summary, facts("clean verify -Pintegration", "claude-code", "18% faster than usual"))
                .body();

        assertEquals(
                "core: failed\nafter 12.5s \u00B7 2 built, 1 failed\n"
                        + "18% faster than usual \u00B7 clean verify -Pintegration",
                body);
    }

    @Test
    void aLongConciseLineLeavesRoomForOneLineOfFacts() {
        BuildSummary summary = timed(2,
                List.of(timing("api", 9000)), List.of(goal("surefire:test", 8200)));

        String body = formatter.notification(
                        summary, facts("clean verify -Pintegration", "claude-code", "18% slower than usual"))
                .body();

        assertEquals(
                "12.5s (limit 10.0s) \u00B7 2 built \u00B7 slowest: api (9.0s), surefire:test (8.2s)\n"
                        + "18% slower than usual \u00B7 clean verify -Pintegration",
                body);
    }

    @Test
    void factsNeverPushOutFailedModules() {
        BuildSummary summary = failed(3, 0,
                List.of(
                        new ModuleFailure("core", Optional.empty(), false),
                        new ModuleFailure("api", Optional.empty(), false),
                        new ModuleFailure("web", Optional.empty(), false)),
                Optional.empty());

        assertEquals(
                "core: failed\napi: failed\nweb: failed\nafter 12.5s \u00B7 0 built, 3 failed",
                formatter.notification(summary, facts("verify", null, null)).body());
    }

    @ParameterizedTest
    @CsvSource({"Linux, ANSI_X3.4-1968, false", "Linux, UTF-8, true", "Windows 11, Cp1252, true"})
    void usesSymbolsOnlyWhereTheyArriveIntact(String system, String encoding, boolean decorated) {
        Notification notification = MessageFormatter.forSystem(system, encoding)
                .notification(summary(Outcome.SUCCESS, null, 2, 0, List.of(), List.of()));

        assertEquals(decorated ? "\u2705 shop \u00B7 Build succeeded" : "shop - Build succeeded", notification.title());
    }

    @ParameterizedTest
    @CsvSource({"PT0.04S, 0.0s", "PT59.94S, 59.9s", "PT1M, 1m 0s", "PT12M5S, 12m 5s", "PT26H3M4S, 26h 3m 4s"})
    void formatsDurations(Duration duration, String expected) {
        assertEquals(expected, MessageFormatter.duration(duration));
    }

    @Test
    void testTotalsAreTheFirstFactDropped() {
        String totals = "tests: 412 run, 2 failed, 5 skipped";
        BuildSummary summary = new BuildSummary("shop", Outcome.SUCCESS, Duration.ofMillis(12500), Optional.empty(),
                1, 1, 0, 0, List.of(), Optional.empty(), List.of(), List.of());
        MessageFormatter formatter = new MessageFormatter(StandardCharsets.UTF_8);

        String roomy = formatter.notification(summary, new RunFacts(
                Optional.of("verify"), Optional.empty(), Optional.empty(), Optional.of(totals))).body();
        String crowded = formatter.notification(summary, new RunFacts(
                Optional.of("a".repeat(40)), Optional.of("b".repeat(30)), Optional.empty(), Optional.of(totals))).body();

        assertEquals("12.5s\nverify \u00B7 " + totals, roomy);
        assertEquals("12.5s\n" + "a".repeat(40) + "\nstarted by " + "b".repeat(30), crowded);
    }

    private static RunFacts facts(String command, String agent, String trend) {
        return new RunFacts(
                Optional.ofNullable(command),
                Optional.ofNullable(agent),
                Optional.ofNullable(trend),
                Optional.empty());
    }

    private static List<ModuleTiming> slowest(String module, long millis) {
        return List.of(timing(module, millis));
    }

    private static ModuleTiming timing(String module, long millis) {
        return new ModuleTiming(module, Duration.ofMillis(millis));
    }

    private static GoalTiming goal(String goal, long millis) {
        return new GoalTiming(goal, Duration.ofMillis(millis));
    }

    private static BuildSummary timed(int modules, List<ModuleTiming> slowestModules, List<GoalTiming> slowestGoals) {
        return new BuildSummary("shop", Outcome.SUCCESS, Duration.ofMillis(12500),
                Optional.of(Duration.ofSeconds(10)), modules, modules, 0, 0, List.of(), Optional.empty(),
                slowestModules, slowestGoals);
    }

    private static BuildSummary summary(
            Outcome outcome,
            Duration exceeded,
            int modules,
            int failed,
            List<ModuleFailure> failures,
            List<ModuleTiming> slowest) {
        return new BuildSummary("shop", outcome, Duration.ofMillis(12500), Optional.ofNullable(exceeded), modules,
                modules - Math.min(modules, failed), failed, 0, failures, Optional.empty(), slowest, List.of());
    }

    private static BuildSummary failed(
            int modules, int skipped, List<ModuleFailure> failures, Optional<String> cause) {
        int failed = failures.size();
        return new BuildSummary("shop", Outcome.FAILURE, Duration.ofMillis(12500), Optional.empty(), modules,
                Math.max(0, modules - failed - skipped), failed, skipped, failures, cause, List.of(),
                List.of());
    }
}
