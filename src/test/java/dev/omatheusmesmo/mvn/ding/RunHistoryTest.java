package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RunHistoryTest {

    @TempDir
    Path directory;

    @Test
    void saysNothingUntilFiveEarlierRunsExist() {
        RunHistory history = history("shop");
        repeat(history, 4, Outcome.SUCCESS, 10000);

        assertEquals(Optional.empty(), history.record(run(Outcome.SUCCESS, 5000), "verify").text());
        assertEquals(Optional.of("50% faster than usual"), history.record(run(Outcome.SUCCESS, 5000), "verify").text());
    }

    @ParameterizedTest
    @CsvSource(
            value = {
                "10000, 8600, ''",
                "10000, 8500, 15% faster than usual",
                "10000, 12000, 20% slower than usual",
                "2000, 1200, ''"
            })
    void reportsOnlyNotableDifferences(long usual, long now, String expected) {
        RunHistory history = history("shop");
        repeat(history, 5, Outcome.SUCCESS, usual);

        assertEquals(expected, history.record(run(Outcome.SUCCESS, now), "verify").text().orElse(""));
    }

    @Test
    void comparesOnlyRunsOfTheSameGoalsAndModules() {
        RunHistory history = history("shop");
        repeat(history, 5, Outcome.SUCCESS, 10000);

        assertEquals(Optional.empty(), history.record(run(Outcome.SUCCESS, 1000), "clean").text());
        assertEquals(Optional.empty(), history.record(summary(Outcome.SUCCESS, 1000, 1), "verify").text());
    }

    @Test
    void celebratesTheFirstGreenBuildAfterAStreakOfFailures() {
        RunHistory history = history("shop");
        repeat(history, 2, Outcome.SUCCESS, 10000);
        repeat(history, 3, Outcome.FAILURE, 4000);

        assertEquals(
                Optional.of("first green build after 3 failures"),
                history.record(run(Outcome.SUCCESS, 10000), "verify").text());
    }

    @Test
    void aSingleFailureIsNotAStreakAndAFailedRunGetsNoTrend() {
        RunHistory history = history("shop");
        repeat(history, 5, Outcome.SUCCESS, 10000);

        assertEquals(Optional.empty(), history.record(run(Outcome.FAILURE, 1000), "verify").text());
        assertEquals(Optional.empty(), history.record(run(Outcome.SUCCESS, 10000), "verify").text());
    }

    @Test
    void keepsOnlyTheLastRunsWithoutNamingTheProjectOrTheGoals() throws IOException {
        RunHistory history = history("secret-project");
        repeat(history, 30, Outcome.SUCCESS, 10000);

        List<String> lines = Files.readAllLines(history.file());

        assertEquals(RunHistory.KEPT_RUNS, lines.size());
        assertTrue(Files.size(history.file()) <= RunHistory.MAX_FILE_BYTES);
        assertFalse(history.file().toString().contains("secret-project"));
        assertFalse(String.join("", lines).contains("verify"));
        try (var files = Files.list(history.file().getParent())) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void projectsDoNotShareHistory() {
        assertNotEquals(history("shop").file(), history("bank").file());
    }

    @Test
    void skipsDamagedLinesAndKeepsTheRest() throws IOException {
        RunHistory history = history("shop");
        repeat(history, 5, Outcome.SUCCESS, 10000);
        byte[] valid = Files.readAllBytes(history.file());
        Files.write(history.file(), new byte[] {(byte) 0xff, (byte) 0xfe, '\n', 'S', ' ', 'x', '\n'});
        Files.write(history.file(), valid, java.nio.file.StandardOpenOption.APPEND);

        assertEquals(Optional.of("50% faster than usual"), history.record(run(Outcome.SUCCESS, 5000), "verify").text());
        assertEquals(6, Files.readAllLines(history.file()).size());
    }

    @Test
    void replacesAnOversizedFile() throws IOException {
        RunHistory history = history("shop");
        Files.createDirectories(history.file().getParent());
        Files.writeString(history.file(), "x".repeat(RunHistory.MAX_FILE_BYTES + 1));

        assertEquals(Optional.empty(), history.record(run(Outcome.SUCCESS, 5000), "verify").text());
        assertEquals(1, Files.readAllLines(history.file()).size());
    }

    @Test
    void anUnusableLocationCostsOnlyTheTrend() throws IOException {
        Files.writeString(directory.resolve("history"), "a file where the directory belongs");

        assertEquals(Optional.empty(), history("shop").record(run(Outcome.SUCCESS, 5000), "verify").text());
    }

    private RunHistory history(String project) {
        return new RunHistory(directory, directory.resolve(project));
    }

    private static void repeat(RunHistory history, int times, Outcome outcome, long millis) {
        IntStream.range(0, times).forEach(index -> history.record(run(outcome, millis), "verify"));
    }

    private static BuildSummary run(Outcome outcome, long millis) {
        return summary(outcome, millis, 3);
    }

    private static BuildSummary summary(Outcome outcome, long millis, int modules) {
        return new BuildSummary("shop", outcome, Duration.ofMillis(millis), Optional.empty(), modules, modules, 0, 0,
                List.of(), Optional.empty(), List.of(), List.of());
    }
}
