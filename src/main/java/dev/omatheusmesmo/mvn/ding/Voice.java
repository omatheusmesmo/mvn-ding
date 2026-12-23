package dev.omatheusmesmo.mvn.ding;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Picks what a personality says about a build. The first situation that applies and has variants in the pack wins, in
 * this order: recovered, long, faster or slower, late; otherwise the plain outcome. The variant is random, but never
 * the one used last time in this JVM when there is another. {@code {project}} and {@code {duration}} are filled in.
 */
final class Voice {

    static final Duration VERY_LONG = Duration.ofMinutes(10);
    static final int MAX_HEADLINE_LENGTH = 60;

    private static final LocalTime LATE_FROM = LocalTime.of(22, 0);
    private static final LocalTime LATE_UNTIL = LocalTime.of(5, 0);
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(project|duration)}");
    private static final Map<String, Integer> RECENT = new ConcurrentHashMap<>();

    private final Personality personality;
    private final Clock clock;
    private final RandomGenerator random;
    private final Map<String, Integer> previous;

    Voice(Personality personality, Clock clock, RandomGenerator random, Map<String, Integer> previous) {
        this.personality = personality;
        this.clock = clock;
        this.random = random;
        this.previous = previous;
    }

    static Voice of(Personality personality) {
        return new Voice(personality, Clock.systemDefaultZone(), new SplittableRandom(), RECENT);
    }

    /**
     * Empty when the pack says nothing about this outcome, which leaves the classic wording.
     *
     * @param trend how the run compares with earlier ones
     */
    Optional<Personality.Line> line(BuildSummary summary, RunHistory.Trend.Kind trend) {
        return situations(summary, trend).stream()
                .filter(personality.lines()::containsKey)
                .findFirst()
                .map(situation -> filled(choose(situation), summary));
    }

    private List<String> situations(BuildSummary summary, RunHistory.Trend.Kind trend) {
        String outcome = summary.kind().name().toLowerCase(Locale.ROOT);
        List<String> situations = new ArrayList<>();
        if (trend == RunHistory.Trend.Kind.RECOVERED) {
            situations.add(outcome + ".recovered");
        }
        if (summary.duration().compareTo(VERY_LONG) >= 0) {
            situations.add(outcome + ".long");
        }
        if (trend == RunHistory.Trend.Kind.FASTER) {
            situations.add(outcome + ".faster");
        }
        if (trend == RunHistory.Trend.Kind.SLOWER) {
            situations.add(outcome + ".slower");
        }
        LocalTime now = LocalTime.now(clock);
        if (!now.isBefore(LATE_FROM) || now.isBefore(LATE_UNTIL)) {
            situations.add(outcome + ".late");
        }
        situations.add(outcome);
        return situations;
    }

    private Personality.Line choose(String situation) {
        List<Personality.Line> variants = personality.lines().get(situation);
        String key = personality.name() + "/" + situation;
        Integer last = previous.get(key);
        boolean avoid = last != null && last < variants.size() && variants.size() > 1;
        int index = random.nextInt(avoid ? variants.size() - 1 : variants.size());
        if (avoid && index >= last) {
            index++;
        }
        previous.put(key, index);
        return variants.get(index);
    }

    private static Personality.Line filled(Personality.Line line, BuildSummary summary) {
        return new Personality.Line(
                capped(fill(line.headline(), summary)),
                line.note().map(note -> fill(note, summary)),
                line.emoji());
    }

    private static String fill(String template, BuildSummary summary) {
        return PLACEHOLDER.matcher(template).replaceAll(found -> Matcher.quoteReplacement(
                found.group(1).equals("project") ? summary.project() : MessageFormatter.duration(summary.duration())));
    }

    private static String capped(String headline) {
        if (headline.codePointCount(0, headline.length()) <= MAX_HEADLINE_LENGTH) {
            return headline;
        }
        return headline.substring(0, headline.offsetByCodePoints(0, MAX_HEADLINE_LENGTH - 3)) + "...";
    }
}
