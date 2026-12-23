package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunReportTest {

    private final MessageFormatter formatter = new MessageFormatter(StandardCharsets.UTF_8);

    @TempDir
    Path directory;

    private int reportsAsked;

    @Test
    void theFullBodySaysWhatRanAndWhoStartedIt() {
        RunReport report = report(DingDetail.FULL, true, List.of("clean", "verify"), List.of("integration"),
                Optional.of("claude-code"));

        assertEquals("12.5s\nclean verify -Pintegration \u00B7 started by claude-code", body(report));
    }

    @Test
    void theShortBodyKeepsOnlyTheBuildItself() {
        RunReport report = report(DingDetail.SHORT, true, List.of("verify"), List.of("ci"), Optional.of("codex"));

        assertEquals("12.5s", body(report));
    }

    @Test
    void testTotalsFollowTheOtherFactsAndOnlyTheFullBodyReadsThem() throws IOException {
        Path reports = Files.createDirectories(directory.resolve("target/surefire-reports"));
        Files.writeString(reports.resolve("TEST-a.xml"),
                "<testsuite tests=\"4\" failures=\"0\" errors=\"0\" skipped=\"1\"/>");

        String brief = body(report(DingDetail.SHORT, false, List.of("verify"), List.of(), Optional.empty()));
        int askedWhenShort = reportsAsked;
        String full = body(report(DingDetail.FULL, false, List.of("verify"), List.of(), Optional.empty()));

        assertEquals("12.5s", brief);
        assertEquals(0, askedWhenShort);
        assertEquals("12.5s\nverify \u00B7 tests: 4 run, 1 skipped", full);
    }

    @Test
    void anUnidentifiedAgentIsNotNamed() {
        RunReport report = report(DingDetail.FULL, false, List.of("verify"), List.of(), Optional.of("unknown"));

        assertEquals("12.5s\nverify", body(report));
    }

    @Test
    void goalsAreShortenedCleanedAndCapped() {
        RunReport coordinates = report(DingDetail.FULL, false,
                List.of("org.apache.maven.plugins:maven-dependency-plugin:3.8.1:tree"), List.of(), Optional.empty());
        RunReport hostile = report(DingDetail.FULL, false,
                List.of("\u001B[31mverify\u0007 \"now\"\nsecond line"), List.of(), Optional.empty());
        RunReport endless = report(DingDetail.FULL, false, List.of("a".repeat(200)), List.of(), Optional.empty());

        assertEquals("12.5s\ndependency:tree", body(coordinates));
        assertEquals("12.5s\nverify 'now'", body(hostile));
        assertEquals("12.5s\n" + "a".repeat(RunReport.MAX_COMMAND_LENGTH - 3) + "...", body(endless));
    }

    @Test
    void historyIsKeptUnderTheCacheDirectoryOnlyWhenEnabled() {
        body(report(DingDetail.FULL, false, List.of("verify"), List.of(), Optional.empty()));
        boolean afterDisabled = Files.exists(directory.resolve("cache"));

        body(report(DingDetail.SHORT, true, List.of("verify"), List.of(), Optional.empty()));

        assertFalse(afterDisabled);
        assertTrue(Files.isDirectory(directory.resolve("cache/mvn-ding/history")));
    }

    @Test
    void bothDetailsIdentifyTheCheckoutInTheTitle() throws IOException {
        Path head = directory.resolve("project/.git/HEAD");
        Files.createDirectories(head.getParent());
        Files.writeString(head, "ref: refs/heads/feat/login\n");

        for (DingDetail detail : DingDetail.values()) {
            Notification notification = notification(report(detail, false, List.of(), List.of(), Optional.empty()));

            assertEquals("\u2705 shop (feat/login) \u00B7 Build succeeded", notification.title());
            assertTrue(notification.replaceKey().isPresent());
        }
    }

    private RunReport report(
            DingDetail detail, boolean history, List<String> goals, List<String> profiles, Optional<String> agent) {
        DingConfig config =
                new DingConfig(DingMode.AUTO, true, Optional.empty(), Map.of(), detail, history,
                        AgentPolicy.DESKTOP_OFF, "classic", Duration.ofMinutes(1),
                        CommandHookNotifier.Settings.NONE);
        Path project = directory.resolve("project");
        Voice voice = Voice.of(Personality.load(config.personality(), project));
        TestReports tests = new TestReports(() -> {
            reportsAsked++;
            return List.of(directory.resolve("target").toString());
        }, Instant.EPOCH);
        return new RunReport(config, project, goals, profiles, agent, CheckoutIdentity.read(project), voice, tests);
    }

    private String body(RunReport report) {
        return notification(report).body();
    }

    private Notification notification(RunReport report) {
        BuildSummary summary = new BuildSummary("shop", Outcome.SUCCESS, Duration.ofMillis(12500), Optional.empty(),
                1, 1, 0, 0, List.of(), Optional.empty(), List.of(), List.of());
        Map<String, String> environment = Map.of("XDG_CACHE_HOME", directory.resolve("cache").toString());
        return report.notification(formatter, summary, environment, directory.toString());
    }
}
