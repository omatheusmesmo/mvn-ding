package dev.omatheusmesmo.mvn.ding;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The last {@link #KEPT_RUNS} runs of one project, in a small local file named after a hash of the project root. Each
 * line holds the outcome, the duration, the module count and a hash of the goals and profiles; no names or paths.
 *
 * <p>Only runs of the same goals and profiles are compared, and only a successful run gets a trend, once
 * {@link #MIN_PRIOR_RUNS} earlier runs exist. A streak of at least {@link #MIN_FAILURE_STREAK} failures that just
 * ended is reported first. Otherwise the duration is compared with the median of the successful runs with the same
 * module count, and reported when it differs by at least {@link #NOTABLE_PERCENT} percent and one second.
 */
final class RunHistory {

    static final int KEPT_RUNS = 20;
    static final int MIN_PRIOR_RUNS = 5;
    static final int MIN_FAILURE_STREAK = 2;
    static final int NOTABLE_PERCENT = 15;
    static final int MAX_FILE_BYTES = 8192;

    private static final Logger LOGGER = LoggerFactory.getLogger(RunHistory.class);
    private static final long NOTABLE_MILLIS = 1000;
    private static final Pattern LINE = Pattern.compile("([SF]) (\\d{1,12}) (\\d{1,6}) ([0-9a-f]{64})");

    private final Path file;

    /** How a run compares with the earlier ones. The value counts failures or percent, according to the kind. */
    record Trend(Kind kind, long value) {

        enum Kind {
            NONE,
            RECOVERED,
            FASTER,
            SLOWER
        }

        static final Trend NONE = new Trend(Kind.NONE, 0);

        Optional<String> text() {
            return Optional.ofNullable(switch (kind) {
                case NONE -> null;
                case RECOVERED -> "first green build after " + value + " failures";
                case FASTER -> value + "% faster than usual";
                case SLOWER -> value + "% slower than usual";
            });
        }
    }

    RunHistory(Path cacheDirectory, Path projectRoot) {
        this.file = cacheDirectory
                .resolve("history")
                .resolve(hash(projectRoot.toAbsolutePath().normalize().toString()) + ".txt");
    }

    Path file() {
        return file;
    }

    /** Adds the run and says how it compares with the earlier ones. A history problem only costs the trend. */
    Trend record(BuildSummary summary, String command) {
        Run run = new Run(
                summary.outcome() == Outcome.SUCCESS,
                summary.duration().toMillis(),
                summary.reactorSize(),
                hash(command));
        try {
            List<Run> runs = read();
            Trend trend = trend(runs, run);
            runs.add(run);
            write(runs.subList(Math.max(0, runs.size() - KEPT_RUNS), runs.size()));
            return trend;
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Unable to update the run history {}", file, e);
            return Trend.NONE;
        }
    }

    private static Trend trend(List<Run> earlier, Run run) {
        List<Run> same = earlier.stream()
                .filter(previous -> previous.command().equals(run.command()))
                .toList();
        if (!run.succeeded() || same.size() < MIN_PRIOR_RUNS) {
            return Trend.NONE;
        }
        int failures = 0;
        while (failures < same.size() && !same.get(same.size() - 1 - failures).succeeded()) {
            failures++;
        }
        if (failures >= MIN_FAILURE_STREAK) {
            return new Trend(Trend.Kind.RECOVERED, failures);
        }
        return comparedWithUsual(same, run);
    }

    private static Trend comparedWithUsual(List<Run> same, Run run) {
        long[] durations = same.stream()
                .filter(previous -> previous.succeeded() && previous.modules() == run.modules())
                .mapToLong(Run::millis)
                .sorted()
                .toArray();
        if (durations.length < MIN_PRIOR_RUNS) {
            return Trend.NONE;
        }
        long usual = (durations[(durations.length - 1) / 2] + durations[durations.length / 2]) / 2;
        long difference = Math.abs(run.millis() - usual);
        if (usual == 0 || difference < NOTABLE_MILLIS || difference * 100 < usual * NOTABLE_PERCENT) {
            return Trend.NONE;
        }
        Trend.Kind direction = run.millis() < usual ? Trend.Kind.FASTER : Trend.Kind.SLOWER;
        return new Trend(direction, difference * 100 / usual);
    }

    private List<Run> read() throws IOException {
        List<Run> runs = new ArrayList<>();
        if (!Files.isRegularFile(file) || Files.size(file) > MAX_FILE_BYTES) {
            return runs;
        }
        new String(Files.readAllBytes(file), StandardCharsets.UTF_8).lines().forEach(line -> {
            Matcher fields = LINE.matcher(line);
            if (fields.matches()) {
                runs.add(new Run(
                        fields.group(1).equals("S"),
                        Long.parseLong(fields.group(2)),
                        Integer.parseInt(fields.group(3)),
                        fields.group(4)));
            }
        });
        return runs;
    }

    private void write(List<Run> runs) throws IOException {
        String content = runs.stream()
                .map(run -> (run.succeeded() ? "S " : "F ") + run.millis() + " " + run.modules() + " " + run.command()
                        + "\n")
                .collect(Collectors.joining());
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "history", ".tmp");
        try {
            Files.writeString(temporary, content);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String hash(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Run(boolean succeeded, long millis, int modules, String command) {
    }
}
