package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class PersonalityTest {

    private static final int MAX_SHIPPED_HEADLINE = 36;
    private static final Pattern PLACEHOLDERS = Pattern.compile("\\{([^}]*)}");
    private static final Map<String, Pattern> OUTCOME_WORDS = Map.of(
            "success", Pattern.compile("(?i)pass|succe|build ok"),
            "failure", Pattern.compile("(?i)fail"),
            "slow", Pattern.compile("(?i)slow|long|eventually|marathon|a while"));

    private final MessageFormatter formatter = new MessageFormatter(StandardCharsets.UTF_8);

    @TempDir
    Path directory;

    static List<String> shippedPacks() throws IOException, URISyntaxException {
        Path packs = Path.of(PersonalityTest.class.getResource("/personalities").toURI());
        try (Stream<Path> files = Files.list(packs)) {
            return files.map(file -> file.getFileName().toString().replace(".properties", ""))
                    .sorted()
                    .toList();
        }
    }

    @Test
    void theFiveDocumentedPacksShip() throws Exception {
        assertEquals(List.of("classic", "dry", "friendly", "hype", "minimal"), shippedPacks());
    }

    @ParameterizedTest
    @MethodSource("shippedPacks")
    void aShippedPackIsCompleteShortAndPlain(String name) throws IOException {
        Properties raw = raw(name);
        assertEquals(List.of(), Personality.ignored(raw));
        assertEquals(name.equals("minimal") ? "off" : null, raw.getProperty("emoji"));
        for (String key : raw.stringPropertyNames()) {
            String text = raw.getProperty(key);
            assertTrue(text.chars().allMatch(character -> character >= ' ' && character <= '~'), text);
            PLACEHOLDERS.matcher(text).results()
                    .forEach(found -> assertTrue(List.of("project", "duration").contains(found.group(1)), text));
        }
        Personality pack = Personality.load(name, directory);
        for (String outcome : OUTCOME_WORDS.keySet()) {
            List<Personality.Line> variants = pack.lines().getOrDefault(outcome, List.of());
            int required = name.equals(Personality.CLASSIC) ? 1 : name.equals("minimal") ? 6 : 10;
            assertTrue(variants.size() >= required, name + " " + outcome);
        }
        pack.lines().forEach((situation, variants) -> variants.forEach(line -> {
            String outcome = situation.split("\\.")[0];
            assertTrue(OUTCOME_WORDS.get(outcome).matcher(line.headline()).find(), line.headline());
            assertEquals(outcome.equals("failure"), line.headline().toLowerCase(Locale.ROOT).contains("fail"),
                    line.headline());
            assertTrue(line.headline().length() <= MAX_SHIPPED_HEADLINE, line.headline());
            assertTrue(line.note().map(String::length).orElse(0) <= MessageFormatter.LINE_WIDTH, line.toString());
        }));
    }

    @Test
    void noLineIsRepeatedWithinOrAcrossPacks() throws Exception {
        List<String> seen = new ArrayList<>();
        for (String name : shippedPacks()) {
            Properties raw = raw(name);
            raw.stringPropertyNames().stream()
                    .filter(key -> !key.equals("emoji"))
                    .forEach(key -> seen.add(raw.getProperty(key)));
        }
        List<String> repeated = seen.stream()
                .filter(text -> seen.indexOf(text) != seen.lastIndexOf(text))
                .filter(text -> !text.startsWith("Passing again"))
                .toList();

        assertEquals(List.of(), repeated);
    }

    @ParameterizedTest
    @MethodSource("shippedPacks")
    void theTerminalLineIsTheSameUnderEveryPack(String name) {
        for (BuildSummary summary : List.of(success(), failure(), slow())) {
            Optional<Personality.Line> words = first(name, summary);

            assertEquals(formatter.terminalLine(summary), formatter.saying(words).terminalLine(summary));
        }
    }

    @Test
    void classicIsExactlyTheDefaultWording() {
        for (BuildSummary summary : List.of(success(), failure(), slow())) {
            assertEquals(
                    formatter.notification(summary),
                    formatter.saying(first("classic", summary)).notification(summary));
        }
    }

    @Test
    void aPersonalityChangesTheHeadlineAndKeepsEveryFact() {
        Notification plain = formatter.notification(failure());

        Notification dry = formatter.saying(first("dry", failure())).notification(failure());

        assertEquals("\u274C shop \u00B7 Build failed, with regrets", dry.title());
        assertEquals(plain.body() + "\nThe evidence is listed.", dry.body());
    }

    @Test
    void minimalDropsTheEmojiOnly() {
        Notification notification = formatter.saying(first("minimal", success())).notification(success());

        assertEquals("shop \u00B7 Passed", notification.title());
        assertEquals("12.5s", notification.body());
    }

    @Test
    void theNoteNeverTakesTheRoomOfAFact() {
        RunFacts facts = new RunFacts(
                Optional.of("clean verify"), Optional.of("claude-code"), Optional.of("18% faster than usual"), Optional.empty());

        Notification notification = formatter.saying(first("dry", failure())).notification(failure(), facts);

        assertEquals(formatter.notification(failure(), facts).body(), notification.body());
    }

    @Test
    void aLocaleWithoutUnicodeGetsPlainLetters() {
        Personality.Line words = new Personality.Line("Compila\u00E7\u00E3o ok \uD83C\uDF89", Optional.empty(), true);

        Notification notification = new MessageFormatter(StandardCharsets.US_ASCII)
                .saying(Optional.of(words))
                .notification(success());

        assertEquals("shop - Compilacao ok", notification.title());
    }

    @Test
    void aUsersPackIsReadRelativeToTheProjectAndFallsBackPerOutcome() throws IOException {
        Files.createDirectories(directory.resolve(".mvn"));
        Files.writeString(directory.resolve(".mvn/team.properties"), """
                success.2=Second
                success.1=Deu bom, {project}
                success.1.note=\\u001b[31mred\\nsecond line
                """);

        Personality pack = Personality.load(".mvn/team.properties", directory);

        assertEquals(
                List.of(
                        new Personality.Line("Deu bom, {project}", Optional.of("red"), true),
                        new Personality.Line("Second", Optional.empty(), true)),
                pack.lines().get("success"));
        Optional<Personality.Line> words =
                new Voice(pack, Clock.systemUTC(), new Random(1), new HashMap<>())
                        .line(failure(), RunHistory.Trend.Kind.NONE);
        assertEquals("\u274C shop \u00B7 Build failed", formatter.saying(words).notification(failure()).title());
    }

    @Test
    void propertiesWithNoEffectAreNamed() throws IOException {
        Properties properties = new Properties();
        properties.load(new StringReader("""
                emoji=maybe
                success.1=Passed
                success.1.note=Done
                failure.1.note=Orphan
                sucess.2=Typo
                slow.weekend.1=Unknown situation
                """));

        assertEquals(
                List.of("emoji", "failure.1.note", "slow.weekend.1", "sucess.2"), Personality.ignored(properties));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Friendly", "nope", "../nope.properties", "bad\u0000path"})
    void anUnknownSettingFallsBackToClassic(String setting) {
        assertEquals(Personality.CLASSIC, Personality.load(setting, directory).name());
    }

    @ParameterizedTest
    @ValueSource(strings = {"success.1=ok\nbroken=\\uZZZZ", "nothing here", "success.one=x", "success.1= "})
    void aMalformedOrEmptyPackFallsBackToClassic(String content) throws IOException {
        Files.writeString(directory.resolve("mine.properties"), content);

        assertEquals(Personality.CLASSIC, Personality.load("mine.properties", directory).name());
    }

    @Test
    void anOversizedPackIsRefused() throws IOException {
        Path file = directory.resolve("mine.properties");
        Files.writeString(file, "success.1=ok\n#" + "x".repeat(Personality.MAX_PACK_BYTES));

        assertEquals(Personality.CLASSIC, Personality.load(file.toString(), directory).name());
        assertFalse(Personality.load(file.toString(), directory).lines().isEmpty());
    }

    private Optional<Personality.Line> first(String name, BuildSummary summary) {
        String outcome = summary.kind().name().toLowerCase(Locale.ROOT);
        return Optional.of(Personality.load(name, directory).lines().get(outcome).get(0));
    }

    private static Properties raw(String name) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                PersonalityTest.class.getResourceAsStream("/personalities/" + name + ".properties"),
                StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    private static BuildSummary success() {
        return summary(Outcome.SUCCESS, Optional.empty(), List.of());
    }

    private static BuildSummary slow() {
        return summary(Outcome.SUCCESS, Optional.of(Duration.ofSeconds(10)), List.of());
    }

    private static BuildSummary failure() {
        return summary(Outcome.FAILURE, Optional.empty(),
                List.of(new ModuleFailure("shop", Optional.of("surefire:test"), true)));
    }

    private static BuildSummary summary(Outcome outcome, Optional<Duration> limit, List<ModuleFailure> failures) {
        return new BuildSummary("shop", outcome, Duration.ofMillis(12500), limit, 1, 1 - failures.size(),
                failures.size(), 0, failures, Optional.empty(), List.of(), List.of());
    }
}
