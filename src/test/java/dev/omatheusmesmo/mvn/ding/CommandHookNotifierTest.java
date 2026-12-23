package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CommandHookNotifierTest {

    private static final Notification NOTIFICATION =
            new Notification(NotificationKind.FAILURE, "shop - Build failed", "core: failed\nafter 1m 5s");

    @TempDir
    Path directory;

    private final RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);

    @Test
    void aFailedBuildIsDescribedThroughTheEnvironmentOnly() throws IOException {
        Files.createDirectories(directory.resolve(".git"));
        Files.writeString(directory.resolve(".git/HEAD"), "ref: refs/heads/feat/login\n");
        BuildSummary summary = summary(
                "shop", Outcome.FAILURE, false, List.of("core", "api"), Optional.of("There are test failures."));

        send(report(DingMode.AUTO, "notify --now", "claude-code"), summary, Map.of(), NOTIFICATION);

        assertEquals(List.of(List.of("notify", "--now")), runner.launched);
        assertEquals(
                Map.ofEntries(
                        Map.entry("MVN_DING_OUTCOME", "failure"),
                        Map.entry("MVN_DING_PROJECT", "shop"),
                        Map.entry("MVN_DING_TITLE", "shop - Build failed"),
                        Map.entry("MVN_DING_BODY", "core: failed | after 1m 5s"),
                        Map.entry("MVN_DING_DURATION_SECONDS", "65"),
                        Map.entry("MVN_DING_MODULES_BUILT", "1"),
                        Map.entry("MVN_DING_MODULES_FAILED", "2"),
                        Map.entry("MVN_DING_MODULES_SKIPPED", "3"),
                        Map.entry("MVN_DING_FAILED_MODULES", "core,api"),
                        Map.entry("MVN_DING_CAUSE", "There are test failures."),
                        Map.entry("MVN_DING_GOALS", "clean verify"),
                        Map.entry("MVN_DING_AGENT", "claude-code"),
                        Map.entry("MVN_DING_CHECKOUT", "feat/login"),
                        Map.entry("MVN_DING_PROJECT_DIR", directory.toAbsolutePath().toString())),
                runner.environments.get(0));
    }

    @ParameterizedTest
    @CsvSource({"false, success", "true, slow"})
    void aSuccessfulBuildLeavesNoStaleValues(boolean slow, String outcome) {
        BuildSummary summary = summary("shop", Outcome.SUCCESS, slow, List.of(), Optional.empty());

        send(report(DingMode.AUTO, "notify", null), summary, Map.of(), NOTIFICATION);

        Map<String, String> variables = runner.environments.get(0);
        assertEquals(outcome, variables.get("MVN_DING_OUTCOME"));
        assertEquals("", variables.get("MVN_DING_CAUSE"));
        assertEquals("", variables.get("MVN_DING_FAILED_MODULES"));
        assertEquals("", variables.get("MVN_DING_AGENT"));
    }

    @Test
    void hostileTextArrivesAsOneCappedPrintableLine() {
        String hostile = "a\u001B[31mred\u001B[0m\u0007\u0000 \"; rm -rf ~\nsecond line";
        BuildSummary summary = summary(
                hostile, Outcome.FAILURE, false, List.of(hostile, "m".repeat(500)), Optional.of("x".repeat(5000)));
        Notification notification = new Notification(NotificationKind.FAILURE, hostile, hostile);

        send(report(DingMode.AUTO, "notify", hostile), summary, Map.of(), notification);

        assertEquals(List.of(List.of("notify")), runner.launched);
        Map<String, String> variables = runner.environments.get(0);
        assertEquals("ared '; rm -rf ~", variables.get("MVN_DING_PROJECT"));
        assertEquals("ared '; rm -rf ~ | second line", variables.get("MVN_DING_BODY"));
        assertTrue(variables.values().stream()
                .allMatch(value -> value.length() <= FailureCause.MAX_LENGTH
                        && value.chars().noneMatch(Character::isISOControl)), variables.toString());
    }

    @Test
    void aProjectDirectoryThatWouldBeAlteredIsNotPassed() {
        RunReport report = new RunReport(
                config(DingMode.AUTO, settings("notify")),
                directory.resolve("two  spaces"),
                List.of(),
                List.of(),
                Optional.empty(),
                CheckoutIdentity.read(directory),
                voice(),
                new TestReports(List::of, Instant.EPOCH));

        send(report, success(Duration.ofSeconds(1)), Map.of(), NOTIFICATION);

        assertEquals("", runner.environments.get(0).get("MVN_DING_PROJECT_DIR"));
    }

    @ParameterizedTest
    @CsvSource({
        "SUCCESS, 59,  false",
        "SUCCESS, 60,  false",
        "FAILURE, 59,  false",
        "FAILURE, 60,  true",
        "SLOW,    600, true"
    })
    void runsOnlyForTheChosenResultsAndLongEnoughBuilds(NotificationKind kind, long seconds, boolean runs) {
        CommandHookNotifier.Settings settings = new CommandHookNotifier.Settings(
                Optional.of("notify"),
                Set.of(NotificationKind.FAILURE, NotificationKind.SLOW),
                Optional.of(Duration.ofMinutes(1)));
        BuildSummary summary = new BuildSummary(
                "shop",
                kind == NotificationKind.FAILURE ? Outcome.FAILURE : Outcome.SUCCESS,
                Duration.ofSeconds(seconds),
                kind == NotificationKind.SLOW ? Optional.of(Duration.ofSeconds(1)) : Optional.empty(),
                1, 1, 0, 0, List.of(), Optional.empty(), List.of(), List.of());

        Optional<Notifier> hook =
                CommandHookNotifier.forBuild(report(config(DingMode.AUTO, settings), null), summary, Map.of(), runner);

        assertEquals(runs, hook.isPresent());
    }

    @ParameterizedTest
    @CsvSource({
        "AUTO, true,  false",
        "AUTO, TRUE,  false",
        "ON,   true,  true",
        "AUTO, false, true"
    })
    void staysOutOfCiUnlessForced(DingMode mode, String ci, boolean runs) {
        send(report(mode, "notify", null), success(Duration.ofSeconds(1)), Map.of("CI", ci), NOTIFICATION);

        assertEquals(runs, !runner.launched.isEmpty());
    }

    @Test
    void runsOverSshAndWithoutADisplay() {
        send(report(DingMode.AUTO, "notify", null), success(Duration.ofSeconds(1)),
                Map.of("SSH_CONNECTION", "x", "CLAUDE_CODE_REMOTE", "true"), NOTIFICATION);

        assertEquals(1, runner.launched.size());
    }

    @ParameterizedTest
    @CsvSource({"''", "'   '", "notify 'unclosed"})
    void anUnusableCommandRunsNothing(String command) {
        send(report(DingMode.AUTO, command, null), success(Duration.ofSeconds(1)), Map.of(), NOTIFICATION);

        assertTrue(runner.launched.isEmpty());
    }

    @Test
    void aCommandThatCannotStartDoesNotStopTheOtherChannels() {
        RecordingRunner broken = new RecordingRunner(CommandResult.SUCCEEDED, "absent");
        Notifier hook = CommandHookNotifier.forBuild(
                        report(DingMode.AUTO, "absent", null), success(Duration.ofSeconds(1)), Map.of(), broken)
                .orElseThrow();
        List<Notification> delivered = new ArrayList<>();

        new NotificationDispatcher(Duration.ofSeconds(5)).dispatch(List.of(hook, delivered::add), NOTIFICATION);

        assertFalse(delivered.isEmpty());
        assertTrue(broken.launched.isEmpty());
    }

    private void send(
            RunReport report, BuildSummary summary, Map<String, String> environment, Notification notification) {
        CommandHookNotifier.forBuild(report, summary, environment, runner)
                .ifPresent(hook -> hook.send(notification));
    }

    private RunReport report(DingMode mode, String command, String agent) {
        return report(config(mode, settings(command)), agent);
    }

    private RunReport report(DingConfig config, String agent) {
        return new RunReport(
                config,
                directory,
                List.of("clean", "verify"),
                List.of(),
                Optional.ofNullable(agent),
                CheckoutIdentity.read(directory),
                voice(),
                new TestReports(List::of, Instant.EPOCH));
    }

    private Voice voice() {
        return Voice.of(Personality.load(Personality.CLASSIC, directory));
    }

    private static CommandHookNotifier.Settings settings(String command) {
        return new CommandHookNotifier.Settings(Optional.of(command), Set.of(NotificationKind.values()), Optional.empty());
    }

    private static DingConfig config(DingMode mode, CommandHookNotifier.Settings settings) {
        return new DingConfig(mode, true, Optional.empty(), Map.of(), DingDetail.FULL, false,
                AgentPolicy.LONG_BUILDS, "classic", Duration.ofMinutes(1), settings);
    }

    private static BuildSummary success(Duration duration) {
        return new BuildSummary("shop", Outcome.SUCCESS, duration, Optional.empty(), 1, 1, 0, 0,
                List.of(), Optional.empty(), List.of(), List.of());
    }

    private static BuildSummary summary(
            String project, Outcome outcome, boolean slow, List<String> failed, Optional<String> cause) {
        return new BuildSummary(
                project,
                outcome,
                Duration.ofSeconds(65),
                slow ? Optional.of(Duration.ofSeconds(1)) : Optional.empty(),
                6,
                1,
                failed.size(),
                outcome == Outcome.FAILURE ? 3 : 0,
                failed.stream().map(module -> new ModuleFailure(module, Optional.empty(), false)).toList(),
                cause,
                List.of(),
                List.of());
    }
}
