package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class VoiceTest {

    @TempDir
    Path directory;

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            12 | 12500  | NONE      | success
            21 | 12500  | NONE      | success
            22 | 12500  | NONE      | success.late
            4  | 12500  | NONE      | success.late
            5  | 12500  | NONE      | success
            12 | 12500  | FASTER    | success.faster
            12 | 12500  | SLOWER    | success.slower
            12 | 599999 | NONE      | success
            23 | 600000 | SLOWER    | success.long
            23 | 600000 | RECOVERED | success.recovered
            23 | 12500  | FASTER    | success.faster
            """)
    void theMostTellingSituationWins(int hour, long millis, RunHistory.Trend.Kind trend, String expected) {
        Optional<Personality.Line> line = voice(pack("success", "success.late", "success.faster", "success.slower",
                        "success.long", "success.recovered"), hour)
                .line(summary(Outcome.SUCCESS, millis), trend);

        assertEquals(expected, line.orElseThrow().headline());
    }

    @Test
    void aSituationThePackDoesNotDefineIsIgnored() {
        Optional<Personality.Line> line = voice(pack("failure"), 23)
                .line(summary(Outcome.FAILURE, 900_000), RunHistory.Trend.Kind.NONE);

        assertEquals("failure", line.orElseThrow().headline());
    }

    @Test
    void followsTheKindOfTrendThatRunHistoryReports() {
        RunHistory history = new RunHistory(directory.resolve("cache"), directory);
        Voice voice = voice(pack("success", "success.faster", "success.slower", "success.recovered"), 12);
        for (int run = 0; run < RunHistory.MIN_PRIOR_RUNS; run++) {
            history.record(summary(Outcome.SUCCESS, 10_000), "verify");
        }

        assertEquals("success.faster", headline(voice, history, 5_000));
        assertEquals("success.slower", headline(voice, history, 20_000));
        history.record(summary(Outcome.FAILURE, 10_000), "verify");
        history.record(summary(Outcome.FAILURE, 10_000), "verify");
        assertEquals("success.recovered", headline(voice, history, 10_000));
    }

    @Test
    void neverRepeatsTheVariantItUsedLast() {
        Personality pack = new Personality("test", Map.of("success", List.of(line("a"), line("b"), line("c"))));
        Map<String, Integer> memory = new HashMap<>();
        Random random = new Random(7);
        String previous = "";
        Map<String, Integer> seen = new LinkedHashMap<>();

        for (int build = 0; build < 100; build++) {
            String next = new Voice(pack, clock(12), random, memory)
                    .line(summary(Outcome.SUCCESS, 1000), RunHistory.Trend.Kind.NONE)
                    .orElseThrow()
                    .headline();
            assertNotEquals(previous, next);
            seen.merge(next, 1, Integer::sum);
            previous = next;
        }

        assertEquals(3, seen.size(), seen.toString());
    }

    @Test
    void placeholdersAreFilledOnceAndUnknownOnesAreLeft() {
        Personality pack = new Personality("test", Map.of("success",
                List.of(new Personality.Line("{project} in {duration} {who}", Optional.of("{project}$1"), true))));
        BuildSummary summary = new BuildSummary("{duration}", Outcome.SUCCESS, Duration.ofMillis(12500),
                Optional.empty(), 1, 1, 0, 0, List.of(), Optional.empty(), List.of(), List.of());

        Personality.Line line = voice(pack, 12).line(summary, RunHistory.Trend.Kind.NONE).orElseThrow();

        assertEquals("{duration} in 12.5s {who}", line.headline());
        assertEquals(Optional.of("{duration}$1"), line.note());
    }

    private String headline(Voice voice, RunHistory history, long millis) {
        BuildSummary summary = summary(Outcome.SUCCESS, millis);
        return voice.line(summary, history.record(summary, "verify").kind()).orElseThrow().headline();
    }

    private static Personality pack(String... situations) {
        Map<String, List<Personality.Line>> lines = new HashMap<>();
        for (String situation : situations) {
            lines.put(situation, List.of(line(situation)));
        }
        return new Personality("test", lines);
    }

    private static Personality.Line line(String headline) {
        return new Personality.Line(headline, Optional.empty(), true);
    }

    private static Voice voice(Personality pack, int hour) {
        return new Voice(pack, clock(hour), new Random(1), new HashMap<>());
    }

    private static Clock clock(int hour) {
        return Clock.fixed(LocalDateTime.of(2026, 1, 1, hour, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    }

    private static BuildSummary summary(Outcome outcome, long millis) {
        return new BuildSummary("shop", outcome, Duration.ofMillis(millis), Optional.empty(), 1, 1, 0, 0, List.of(),
                Optional.empty(), List.of(), List.of());
    }
}
