package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@EnabledOnOs(OS.LINUX)
class DingIT {

    private static final Map<String, String> AGENT = Map.of("CLAUDECODE", "1");

    @TempDir
    Path directory;

    private MavenFixture fixture;

    @BeforeEach
    void createFixture() throws IOException {
        fixture = new MavenFixture(directory);
    }

    @Test
    void humanSuccessNotifiesTheDesktopAndPrintsNothing() throws Exception {
        fixture.project();

        MavenFixture.Run run = fixture.build(Map.of(), "validate");

        assertEquals(0, run.exitCode(), run.output());
        assertEquals(List.of(), run.pluginLines(), run.output());
        assertTrue(fixture.popups().contains("sample"), fixture.toolCalls());
        assertTrue(fixture.popups().contains("Build succeeded"), fixture.toolCalls());
        assertTrue(fixture.awaitToolCall("canberra-gtk-play -i complete"), fixture.toolCalls());
    }

    @Test
    void popupTitleCarriesTheSymbolsOnAUnicodeLocale() throws Exception {
        fixture.project();

        fixture.build(Map.of("LANG", "C.UTF-8"), "validate");

        assertTrue(fixture.popups().contains("\u2705 sample (project) \u00B7 Build succeeded"), fixture.toolCalls());
    }

    @Test
    void popupNamesTheBranchAndReplacesTheCheckoutsPreviousOne() throws Exception {
        fixture.project();
        Path head = directory.resolve("project/.git/HEAD");
        Files.createDirectories(head.getParent());
        Files.writeString(head, "ref: refs/heads/feat/login\n");

        fixture.build(Map.of("LANG", "C.UTF-8"), "validate");

        assertTrue(fixture.popups().contains("sample (feat/login) \u00B7 Build succeeded"), fixture.toolCalls());
        assertTrue(fixture.popups().contains("--hint=string:x-canonical-private-synchronous:mvn-ding-"),
                fixture.toolCalls());
    }

    @Test
    void popupTitleStaysReadableOnALocaleWithoutThem() throws Exception {
        fixture.project();

        fixture.build(Map.of("LANG", "C", "LC_ALL", "C"), "validate");

        assertTrue(fixture.popups().contains("sample (project) - Build succeeded"), fixture.toolCalls());
    }

    @Test
    void personalityRewordsThePopupAndLeavesTheTerminalLineAlone() throws Exception {
        fixture.project();
        String threshold = "-Dding.slow-build-threshold=PT0.001S";

        MavenFixture.Run run = fixture.build(
                Map.of("LANG", "C.UTF-8", "MVN_DING_PERSONALITY", "minimal"), "validate", threshold);

        assertTrue(fixture.popups().contains("sample (project) \u00B7 "), fixture.toolCalls());
        assertTrue(!fixture.popups().contains("Slow build"), fixture.toolCalls());
        assertTrue(!fixture.popups().contains("\uD83D\uDC22"), fixture.toolCalls());
        assertTrue(run.pluginLines().get(0).contains("build succeeded but was slow after "), run.output());
    }

    @Test
    void successOutputIsIdenticalWithAndWithoutTheExtension() throws Exception {
        fixture.project();
        fixture.build(Map.of(), "validate");
        MavenFixture.Run with = fixture.build(Map.of(), "validate");

        fixture.removeExtension();
        MavenFixture.Run without = fixture.build(Map.of(), "validate");

        assertEquals(without.stableOutput(), with.stableOutput());
    }

    @Test
    void humanFailurePrintsOneLineAndNotifiesTheDesktop() throws Exception {
        fixture.brokenProject();

        MavenFixture.Run run = fixture.build(Map.of(), "compile");

        assertFailedOnTheBrokenSource(run);
        assertEquals(1, run.pluginLines().size(), run.output());
        assertTrue(run.pluginLines().get(0).startsWith("[WARNING] [mvn-ding] broken: build failed"), run.output());
        assertTrue(run.pluginLines().get(0).contains("broken (compiler:compile)"), run.output());
        assertTrue(fixture.popups().contains("--urgency=critical"), fixture.toolCalls());
        assertTrue(fixture.awaitToolCall("canberra-gtk-play -i dialog-error"), fixture.toolCalls());
    }

    @Test
    void parallelReactorReportsTheFailedModule() throws Exception {
        fixture.reactor("alpha", "beta", "gamma");

        MavenFixture.Run run = fixture.build(Map.of(), "compile", "-T", "4", "--fail-at-end");

        assertFailedOnTheBrokenSource(run);
        for (String module : List.of("alpha", "beta", "gamma")) {
            assertTrue(run.output().lines().anyMatch(line -> line.matches(".* " + module + " .*SUCCESS.*")), run.output());
        }
        assertEquals(1, run.pluginLines().size(), run.output());
        assertTrue(fixture.popups().contains("broken: compilation failed (compiler:compile)"), fixture.toolCalls());
        assertTrue(fixture.popups().contains("4 built, 1 failed"), fixture.toolCalls());
        assertTrue(run.pluginLines().get(0).contains("; resume: -rf :broken; cause: \""), run.output());
    }

    @Test
    void haltedReactorCountsSkippedModulesAndOffersToResume() throws Exception {
        fixture.reactor("alpha", "beta");

        MavenFixture.Run run = fixture.build(AGENT, "compile");

        assertNotEquals(0, run.exitCode(), run.output());
        assertEquals(1, run.pluginLines().size(), run.output());
        assertTrue(run.pluginLines().get(0).contains("; skipped: 1; resume: -rf :broken; cause: \""), run.output());
    }

    @Test
    void modulesSkippedAfterAFailureAreNotReportedAsFailed() throws Exception {
        fixture.reactor(List.of("broken", "downstream"), List.of("broken"), Map.of("downstream", "broken"));

        MavenFixture.Run run = fixture.build(Map.of(), "compile");

        assertNotEquals(0, run.exitCode(), run.output());
        assertTrue(run.output().contains("SKIPPED"), run.output());
        assertEquals(1, run.pluginLines().size(), run.output());
        String line = run.pluginLines().get(0);
        assertTrue(line.startsWith("[WARNING] [mvn-ding] "), run.output());
        assertTrue(line.contains("parent"), run.output());
        assertTrue(line.contains("broken"), run.output());
        assertTrue(!line.contains("downstream"), run.output());
    }

    @Test
    void failAtEndNamesEveryFailedModuleOnOneLine() throws Exception {
        fixture.reactor(List.of("first", "healthy", "second"), List.of("first", "second"), Map.of());

        MavenFixture.Run run = fixture.build(Map.of(), "compile", "--fail-at-end");

        assertNotEquals(0, run.exitCode(), run.output());
        assertEquals(1, run.pluginLines().size(), run.output());
        String line = run.pluginLines().get(0);
        assertTrue(line.startsWith("[WARNING] [mvn-ding] "), run.output());
        assertTrue(line.contains("parent"), run.output());
        assertTrue(line.contains("first"), run.output());
        assertTrue(line.contains("second"), run.output());
        assertTrue(!line.contains("healthy"), run.output());
    }

    @Test
    void buildFailingBeforeAnyModuleStillNotifies() throws Exception {
        fixture.unreadableProject();

        MavenFixture.Run run = fixture.build(Map.of(), "validate");

        assertNotEquals(0, run.exitCode(), run.output());
        assertEquals(1, run.pluginLines().size(), run.output());
        assertTrue(run.pluginLines().get(0).contains("; cause: \""), run.output());
        assertTrue(run.pluginLines().get(0).contains("pom.xml"), run.output());
        assertTrue(fixture.popups().contains("Build failed"), fixture.toolCalls());
    }

    @Test
    void capableDaemonPlaysTheSoundNatively() throws Exception {
        fixture.project();
        fixture.daemonCapabilities("'body', 'sound'");

        fixture.build(Map.of(), "validate");

        assertTrue(fixture.popups().contains("--hint=string:sound-name:complete"), fixture.toolCalls());
        assertTrue(!fixture.toolCalls().contains("canberra-gtk-play"), fixture.toolCalls());
    }

    @Test
    void bundledSoundIsPlayedWhenTheSystemHasNone() throws Exception {
        fixture.project();
        fixture.removeSystemSounds();

        fixture.build(Map.of(), "validate");

        assertTrue(fixture.awaitToolCall("mvn-ding/success.wav"), fixture.toolCalls());
    }

    @Test
    void agentSuccessIsCompletelyQuiet() throws Exception {
        fixture.project();

        MavenFixture.Run run = fixture.build(AGENT, "validate");

        assertEquals(0, run.exitCode(), run.output());
        assertEquals(List.of(), run.pluginLines(), run.output());
        assertEquals("", fixture.toolCalls());
    }

    @Test
    void agentBuildLongerThanTheThresholdNotifiesThePerson() throws Exception {
        fixture.project();

        MavenFixture.Run run = fixture.build(AGENT, "validate", "-Dding.long-build-threshold=PT0.001S");

        assertEquals(0, run.exitCode(), run.output());
        assertEquals(List.of(), run.pluginLines(), run.output());
        assertTrue(fixture.popups().contains("Build succeeded"), fixture.toolCalls());
    }

    @Test
    void commandHookReachesThePersonWhereNoPopupCan() throws Exception {
        fixture.brokenProject();
        Path record = directory.resolve("hook.env");
        Path hook = Files.writeString(
                directory.resolve("hook"),
                "#!/bin/sh\nenv | grep '^MVN_DING_' > '" + record + ".partial'\n"
                        + "mv '" + record + ".partial' '" + record + "'\n");
        Files.setPosixFilePermissions(hook, PosixFilePermissions.fromString("rwxr-xr-x"));

        MavenFixture.Run run = fixture.build(
                Map.of("CLAUDECODE", "1", "SSH_CONNECTION", "10.0.0.1 1 10.0.0.2 22",
                        "MVN_DING_COMMAND", "'" + hook + "'"),
                "compile",
                "-Dding.long-build-threshold=PT0.001S");

        assertFailedOnTheBrokenSource(run);
        for (int attempt = 0; attempt < 50 && !Files.exists(record); attempt++) {
            Thread.sleep(100);
        }
        List<String> variables = Files.readAllLines(record);
        assertTrue(variables.contains("MVN_DING_OUTCOME=failure"), variables.toString());
        assertTrue(variables.contains("MVN_DING_PROJECT=broken"), variables.toString());
        assertTrue(variables.contains("MVN_DING_FAILED_MODULES=broken"), variables.toString());
        assertTrue(variables.contains("MVN_DING_GOALS=compile"), variables.toString());
        assertTrue(variables.contains("MVN_DING_AGENT=claude-code"), variables.toString());
        assertTrue(variables.stream().anyMatch(line -> line.startsWith("MVN_DING_BODY=broken: compilation failed")),
                variables.toString());
        assertEquals("", fixture.toolCalls());
    }

    @Test
    void agentFailureKeepsOnlyTheTerminalLine() throws Exception {
        fixture.brokenProject();

        MavenFixture.Run run = fixture.build(AGENT, "compile");

        assertFailedOnTheBrokenSource(run);
        assertEquals(1, run.pluginLines().size(), run.output());
        assertTrue(run.pluginLines().get(0).contains("broken (compiler:compile)"), run.output());
        assertEquals("", fixture.toolCalls());
    }

    @Test
    void environmentModeForcesTheDesktopBackOnUnderAnAgent() throws Exception {
        fixture.project();

        fixture.build(Map.of("CLAUDECODE", "1", "MVN_DING_MODE", "on"), "validate");

        assertTrue(fixture.popups().contains("Build succeeded"), fixture.toolCalls());
    }

    @Test
    void commandLineModeOffSilencesAFailure() throws Exception {
        fixture.brokenProject();

        MavenFixture.Run run = fixture.build(Map.of(), "compile", "-Dding.mode=off");

        assertFailedOnTheBrokenSource(run);
        assertEquals(List.of(), run.pluginLines(), run.output());
        assertEquals("", fixture.toolCalls());
    }

    @Test
    void projectFileControlsAgentPolicySoundAndThreshold() throws Exception {
        fixture.project();
        fixture.configure("""
                ding.agents.claude-code=on
                ding.sound=off
                ding.slow-build-threshold=PT0.001S
                """);

        MavenFixture.Run run = fixture.build(AGENT, "validate");

        assertEquals(0, run.exitCode(), run.output());
        assertEquals(1, run.pluginLines().size(), run.output());
        assertTrue(fixture.popups().contains("Slow build"), fixture.toolCalls());
        assertTrue(!fixture.toolCalls().contains("canberra-gtk-play"), fixture.toolCalls());
    }

    @Test
    void notificationSaysWhatRanAndWhoStartedItAndKeepsHistory() throws Exception {
        fixture.project();

        fixture.build(Map.of("CLAUDECODE", "1", "MVN_DING_MODE", "on"), "validate");

        assertTrue(fixture.popups().contains("validate"), fixture.toolCalls());
        assertTrue(fixture.popups().contains("started by claude-code"), fixture.toolCalls());
        assertTrue(Files.isDirectory(directory.resolve("cache/mvn-ding/history")), fixture.toolCalls());
    }

    @Test
    void testTotalsAreReadOnlyForADeliveredNotification() throws Exception {
        fixture.testedProject();

        MavenFixture.Run quiet = fixture.build(AGENT, "test", "-X");

        assertEquals(0, quiet.exitCode(), quiet.output());
        assertTrue(!quiet.output().contains("test reports"), quiet.output());

        MavenFixture.Run delivered = fixture.build(Map.of(), "test", "-X");

        assertTrue(delivered.output().contains("Read 1 test reports"), delivered.output());
        assertTrue(fixture.popups().contains("tests: 2 run, 1 skipped"), fixture.toolCalls());
    }

    @Test
    void slowParallelBuildNamesItsSlowestModulesAndGoals() throws Exception {
        fixture.reactor("alpha", "beta");

        MavenFixture.Run run = fixture.build(
                Map.of(), "compile", "-T", "4", "-pl", "alpha,beta", "-Dding.slow-build-threshold=PT0.001S");

        assertEquals(0, run.exitCode(), run.output());
        assertEquals(1, run.pluginLines().size(), run.output());
        assertTrue(run.pluginLines().get(0).contains("; slowest modules: "), run.output());
        assertTrue(run.pluginLines().get(0).contains("; slowest goals: "), run.output());
        assertTrue(run.pluginLines().get(0).contains("compiler:compile "), run.output());
    }

    @Test
    void userFileAppliesToAProjectWithoutItsOwnSettings() throws Exception {
        fixture.project();
        fixture.configureUser("ding.agents=on");

        fixture.build(AGENT, "validate");

        assertTrue(fixture.popups().contains("Build succeeded"), fixture.toolCalls());
    }

    @Test
    void agentVariableOverridesTheUserFile() throws Exception {
        fixture.project();
        fixture.configureUser("ding.agents.claude-code=off");

        fixture.build(Map.of("CLAUDECODE", "1", "MVN_DING_AGENTS_CLAUDE_CODE", "on"), "validate");

        assertTrue(fixture.popups().contains("Build succeeded"), fixture.toolCalls());
    }

    @Test
    void commandLineAgentPolicyOverridesTheUserFile() throws Exception {
        fixture.project();
        fixture.configureUser("ding.agents.claude-code=on");

        fixture.build(AGENT, "validate", "-Dding.agents.claude-code=off");

        assertEquals("", fixture.toolCalls());
    }

    @Test
    void failingNotificationToolLeavesTheBuildUntouched() throws Exception {
        fixture.project();
        fixture.breakNotificationTool();

        MavenFixture.Run run = fixture.build(Map.of(), "validate");

        assertEquals(0, run.exitCode(), run.output());
        assertEquals(List.of(), run.pluginLines(), run.output());
    }

    @Test
    void headlessSessionKeepsTheTerminalLineAndCallsNoTools() throws Exception {
        fixture.brokenProject();

        MavenFixture.Run run = fixture.build(Map.of("DISPLAY", ""), "compile", "-Dding.mode=on");

        assertFailedOnTheBrokenSource(run);
        assertEquals(1, run.pluginLines().size(), run.output());
        assertEquals("", fixture.toolCalls());
    }

    @Test
    void ciSessionSaysWhyOnlyInDebugOutput() throws Exception {
        fixture.project();

        MavenFixture.Run quiet = fixture.build(Map.of("CI", "true"), "validate");
        MavenFixture.Run debug = fixture.build(Map.of("CI", "true"), "validate", "-X");

        assertEquals("", fixture.toolCalls());
        assertTrue(!quiet.output().contains("desktop delivery"), quiet.output());
        assertTrue(debug.output().contains("desktop delivery NONE: CI=true"), debug.output());
    }

    @Test
    void forcedModeNotifiesFromACiSession() throws Exception {
        fixture.project();

        fixture.build(Map.of("CI", "true"), "validate", "-Dding.mode=on");

        assertTrue(fixture.popups().contains("Build succeeded"), fixture.toolCalls());
    }

    private static void assertFailedOnTheBrokenSource(MavenFixture.Run run) {
        assertNotEquals(0, run.exitCode(), run.output());
        assertTrue(run.output().contains("on project broken: Compilation failure"), run.output());
        assertTrue(run.output().contains("reached end of file while parsing"), run.output());
    }
}
