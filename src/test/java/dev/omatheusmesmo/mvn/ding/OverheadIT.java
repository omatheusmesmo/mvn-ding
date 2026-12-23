package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * Measures the performance budget on real builds, and enforces it when {@code it.enforceBudget} is true. All install variants are measured in turn within every round, and
 * medians of the differences inside a round are compared with the limits, so drift on a shared machine cancels out.
 *
 * <p>The cost is mostly paid at the start and at the end of a build, so it is measured on short builds of a small
 * reactor, where it is not hidden by timing noise, and compared with the share it would take of the reference build.
 *
 * <p>The budget applies to the {@code lib/ext} install as a whole. Maven spends a noticeable time loading any core
 * extension declared in {@code .mvn/extensions.xml}, so there the budget applies to the cost over an empty one.
 */
@Tag("benchmark")
@EnabledOnOs(OS.LINUX)
class OverheadIT {

    private static final Duration REFERENCE_BUILD = Duration.ofSeconds(10);
    private static final Duration STARTUP_BUDGET = Duration.ofMillis(50);
    private static final Duration OVERHEAD_BUDGET = Duration.ofMillis(100);
    private static final double OVERHEAD_RATIO_BUDGET = 0.01;
    private static final int WARM_UPS = 1;
    private static final int ROUNDS = 21;
    private static final List<String> MODULES = List.of("one", "two", "three", "four", "five");
    private static final int MOJOS_PER_MODULE = 4;
    private static final String EMPTY_GROUP = "dev.omatheusmesmo.benchmark";
    private static final boolean ENFORCE_BUDGET = Boolean.getBoolean("it.enforceBudget");
    private static final Pattern READY = Pattern.compile("mvn-ding ready in (\\d+) microseconds");

    private enum Variant {
        WITHOUT, LIB_EXT, EMPTY_EXTENSION, EXTENSIONS_XML
    }

    @TempDir
    Path directory;

    @Test
    void startupStaysWithinBudget() throws Exception {
        MavenFixture fixture = new MavenFixture(directory);
        fixture.project();
        List<Duration> samples = new ArrayList<>();
        for (int run = 0; run < WARM_UPS + ROUNDS; run++) {
            MavenFixture.Run build = fixture.build(Map.of(), "validate", "-X");
            Matcher ready = READY.matcher(build.output());
            assertTrue(ready.find(), build.output());
            if (run >= WARM_UPS) {
                samples.add(Duration.ofNanos(Long.parseLong(ready.group(1)) * 1000));
            }
        }

        Duration startup = median(samples);

        report("startup (extension setup, after class loading by Maven) median %d ms, samples %s"
                .formatted(startup.toMillis(), millis(samples)));
        if (ENFORCE_BUDGET) {
            assertTrue(startup.compareTo(STARTUP_BUDGET) < 0, "startup took " + startup);
        }
    }

    @Test
    void buildOverheadStaysWithinBudget() throws Exception {
        MavenFixture fixture = new MavenFixture(directory.resolve("fixture"));
        fixture.benchmarkReactor(MODULES, MOJOS_PER_MODULE);
        Path plain = Path.of(MavenFixture.required("it.maven.home"));
        Path extended = copyWithExtension(plain, directory.resolve("maven"));
        installEmptyExtension(Path.of(MavenFixture.required("it.repository")));
        assertLoadedOnlyWhenInstalled(fixture, plain, extended);

        Map<Variant, List<Duration>> timings = new EnumMap<>(Variant.class);
        Variant[] variants = Variant.values();
        for (int round = 0; round < WARM_UPS + ROUNDS; round++) {
            for (int position = 0; position < variants.length; position++) {
                Variant variant = variants[(round + position) % variants.length];
                Duration elapsed = timed(fixture, variant, plain, extended);
                if (round >= WARM_UPS) {
                    timings.computeIfAbsent(variant, key -> new ArrayList<>()).add(elapsed);
                }
            }
        }

        timings.forEach((variant, samples) -> report("%s: build median %d ms, builds %s"
                .formatted(variant, median(samples).toMillis(), millis(samples))));
        Duration libExt = difference("lib/ext", timings, Variant.LIB_EXT, Variant.WITHOUT);
        Duration own = difference(
                "extensions.xml over an empty extension", timings, Variant.EXTENSIONS_XML, Variant.EMPTY_EXTENSION);
        difference("extensions.xml total, not enforced", timings, Variant.EXTENSIONS_XML, Variant.WITHOUT);

        if (ENFORCE_BUDGET) {
            assertAll(() -> assertWithinBudget("lib/ext", libExt), () -> assertWithinBudget("own cost", own));
        }
    }

    private static void assertLoadedOnlyWhenInstalled(MavenFixture fixture, Path plain, Path extended)
            throws IOException, InterruptedException {
        fixture.removeExtension();
        assertTrue(READY.matcher(fixture.buildWith(extended, Map.of(), "validate", "-X").output()).find(), "lib/ext");
        assertFalse(READY.matcher(fixture.buildWith(plain, Map.of(), "validate", "-X").output()).find(), "none");
        fixture.addExtension();
        assertTrue(READY.matcher(fixture.buildWith(plain, Map.of(), "validate", "-X").output()).find(), "declared");
    }

    private static Duration timed(MavenFixture fixture, Variant variant, Path plain, Path extended)
            throws IOException, InterruptedException {
        switch (variant) {
            case WITHOUT, LIB_EXT -> fixture.removeExtension();
            case EMPTY_EXTENSION -> fixture.declareExtension(EMPTY_GROUP, "empty", "1");
            case EXTENSIONS_XML -> fixture.addExtension();
        }
        MavenFixture.Run run = fixture.buildWith(variant == Variant.LIB_EXT ? extended : plain, Map.of(), "validate");
        assertEquals(0, run.exitCode(), run.output());
        return run.elapsed();
    }

    private static Duration difference(
            String label, Map<Variant, List<Duration>> timings, Variant measured, Variant reference) {
        List<Duration> differences = IntStream.range(0, ROUNDS)
                .mapToObj(round -> timings.get(measured).get(round).minus(timings.get(reference).get(round)))
                .toList();
        Duration overhead = median(differences);
        report("%s: overhead median %d ms (%.2f%% of a %d s build), per round %s"
                .formatted(
                        label, overhead.toMillis(), ratio(overhead) * 100,
                        REFERENCE_BUILD.toSeconds(), millis(differences)));
        return overhead;
    }

    private static void assertWithinBudget(String label, Duration overhead) {
        assertTrue(overhead.compareTo(OVERHEAD_BUDGET) < 0, label + " overhead was " + overhead);
        assertTrue(ratio(overhead) < OVERHEAD_RATIO_BUDGET, label + " ratio was " + ratio(overhead));
    }

    private static double ratio(Duration overhead) {
        return (double) overhead.toNanos() / REFERENCE_BUILD.toNanos();
    }

    private static Path copyWithExtension(Path source, Path target) throws IOException {
        try (Stream<Path> paths = Files.walk(source, FileVisitOption.FOLLOW_LINKS)) {
            for (Path path : paths.toList()) {
                Path copy = target.resolve(source.relativize(path).toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(copy);
                } else {
                    Files.copy(path, copy, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
        Path jar = Path.of(MavenFixture.required("it.jar"));
        Files.copy(jar, target.resolve("lib/ext").resolve(jar.getFileName()));
        return target;
    }

    private static void installEmptyExtension(Path repository) throws IOException {
        Path artifact = Files.createDirectories(repository.resolve(EMPTY_GROUP.replace('.', '/') + "/empty/1"));
        new JarOutputStream(Files.newOutputStream(artifact.resolve("empty-1.jar"))).close();
        Files.writeString(artifact.resolve("empty-1.pom"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>%s</groupId>
                  <artifactId>empty</artifactId>
                  <version>1</version>
                </project>
                """.formatted(EMPTY_GROUP));
    }

    private static Duration median(List<Duration> samples) {
        return samples.stream().sorted().toList().get(samples.size() / 2);
    }

    private static List<Long> millis(List<Duration> samples) {
        return samples.stream().map(Duration::toMillis).toList();
    }

    private static void report(String result) {
        System.out.println(result);
        try {
            Files.writeString(
                    Path.of(MavenFixture.required("it.report")),
                    result + System.lineSeparator(),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
