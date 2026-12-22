package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

@DisabledOnOs(OS.WINDOWS)
class ProcessCommandRunnerTest {

    private final ProcessCommandRunner runner = new ProcessCommandRunner(Duration.ofSeconds(1));

    @Test
    void reportsSuccessAndFailureFromTheExitStatus() {
        assertEquals(CommandResult.SUCCEEDED, runner.run(List.of("true")));
        assertEquals(CommandResult.FAILED, runner.run(List.of("false")));
    }

    @Test
    void reportsAMissingTool() {
        assertEquals(CommandResult.MISSING, runner.run(List.of("no-such-notification-tool")));
        assertFalse(runner.launch(List.of("no-such-notification-tool"), Map.of()));
    }

    @Test
    void queryReturnsTheOutputOnlyOfASuccessfulCommand() {
        assertEquals("ready\n", runner.query(List.of("echo", "ready")).orElseThrow());
        assertTrue(runner.query(List.of("false")).isEmpty());
        assertTrue(runner.query(List.of("no-such-notification-tool")).isEmpty());
    }

    @Test
    void killsACommandThatExceedsTheTimeout() {
        ProcessCommandRunner impatient = new ProcessCommandRunner(Duration.ofMillis(100));

        CommandResult result = assertTimeoutPreemptively(
                Duration.ofSeconds(5), () -> impatient.run(List.of("sleep", "30")));

        assertEquals(CommandResult.TIMED_OUT, result);
    }

    @Test
    void commandsShareOneBudgetInsteadOfGettingOneEach() {
        assertTimeoutPreemptively(Duration.ofMillis(1800), () -> {
            assertEquals(CommandResult.TIMED_OUT, runner.run(List.of("sleep", "30")));
            assertEquals(CommandResult.TIMED_OUT, runner.run(List.of("sleep", "30")));
        });
    }

    @Test
    void slowQueryLeavesTimeForTheNextCommand() {
        ProcessCommandRunner shared = new ProcessCommandRunner(Duration.ofSeconds(2));

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            assertTrue(shared.query(List.of("sleep", "30")).isEmpty());
            assertEquals(CommandResult.SUCCEEDED, shared.run(List.of("sleep", "0.3")));
        });
    }

    @Test
    void launchDoesNotWaitForTheCommand() {
        boolean launched = assertTimeoutPreemptively(
                Duration.ofSeconds(2), () -> runner.launch(List.of("sleep", "3"), Map.of()));

        assertTrue(launched);
    }
}
