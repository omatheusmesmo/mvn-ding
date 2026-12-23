package dev.omatheusmesmo.mvn.ding;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The test totals of one build, read from the surefire and failsafe XML reports of the modules that ran either plugin.
 * Only reports modified since the build started count, and only the attributes of their root element are read, from
 * the first {@link #MAX_PROLOG_BYTES} bytes and without DTDs or external entities. A report that cannot be read is
 * left out. The totals are omitted altogether when there are more than {@link #MAX_REPORTS} reports or when reading
 * them takes longer than the budget, because partial numbers would be wrong.
 */
final class TestReports {

    static final int MAX_REPORTS = 200;
    static final int MAX_PROLOG_BYTES = 65_536;
    static final Duration BUDGET = Duration.ofMillis(200);

    private static final Logger LOGGER = LoggerFactory.getLogger(TestReports.class);
    private static final List<String> DIRECTORIES = List.of("surefire-reports", "failsafe-reports");
    private static final Pattern COUNT = Pattern.compile("\\d{1,9}");

    private final Supplier<List<String>> buildDirectories;
    private final Instant buildStart;
    private final Duration budget;

    TestReports(Supplier<List<String>> buildDirectories, Instant buildStart) {
        this(buildDirectories, buildStart, BUDGET);
    }

    TestReports(Supplier<List<String>> buildDirectories, Instant buildStart, Duration budget) {
        this.buildDirectories = buildDirectories;
        this.buildStart = buildStart;
        this.budget = budget;
    }

    /** For example {@code tests: 412 run, 2 failed, 5 skipped}, where errors count as failed. Empty without tests. */
    Optional<String> totals() {
        List<String> directories = buildDirectories.get();
        if (directories.isEmpty()) {
            return Optional.empty();
        }
        long deadline = System.nanoTime() + budget.toNanos();
        FutureTask<Optional<String>> reading = new FutureTask<>(() -> read(directories, deadline));
        Thread reader = new Thread(reading, "mvn-ding-test-reports");
        reader.setDaemon(true);
        reader.start();
        try {
            return reading.get(budget.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            LOGGER.debug("Test totals omitted: reports not read within {}", budget);
        } catch (ExecutionException e) {
            LOGGER.debug("Test totals omitted", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        reading.cancel(true);
        return Optional.empty();
    }

    private Optional<String> read(List<String> directories, long deadline) {
        List<Path> reports = new ArrayList<>();
        for (String directory : directories) {
            for (String name : DIRECTORIES) {
                collect(Path.of(directory, name), reports);
                if (reports.size() > MAX_REPORTS) {
                    LOGGER.debug("Test totals omitted: more than {} reports", MAX_REPORTS);
                    return Optional.empty();
                }
            }
        }
        Counts total = Counts.NONE;
        XMLInputFactory factory = reportParser();
        for (Path report : reports) {
            if (System.nanoTime() - deadline >= 0) {
                LOGGER.debug("Test totals omitted: reports not read within {}", budget);
                return Optional.empty();
            }
            total = total.plus(counts(factory, report));
        }
        LOGGER.debug("Read {} test reports: {}", reports.size(), total);
        return total.text();
    }

    /** Stops one past the cap, which is enough to know that it was exceeded. */
    private void collect(Path directory, List<Path> reports) {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "TEST-*.xml")) {
            for (Path file : files) {
                if (reports.size() > MAX_REPORTS || Thread.currentThread().isInterrupted()) {
                    return;
                }
                if (writtenByThisBuild(file)) {
                    reports.add(file);
                }
            }
        } catch (IOException | DirectoryIteratorException e) {
            LOGGER.debug("Unable to list test reports in {}", directory, e);
        }
    }

    private boolean writtenByThisBuild(Path file) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            return attributes.isRegularFile()
                    && !attributes.lastModifiedTime().toInstant().isBefore(buildStart);
        } catch (IOException e) {
            LOGGER.debug("Unable to inspect the test report {}", file, e);
            return false;
        }
    }

    private static Counts counts(XMLInputFactory factory, Path report) {
        try (InputStream content = Files.newInputStream(report)) {
            return rootCounts(factory, content.readNBytes(MAX_PROLOG_BYTES));
        } catch (IOException | XMLStreamException | RuntimeException e) {
            LOGGER.debug("Ignoring the test report {}", report, e);
            return Counts.NONE;
        }
    }

    /** The JDK's own parser, so that no other implementation on the class path changes what it resolves. */
    private static XMLInputFactory reportParser() {
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory;
    }

    private static Counts rootCounts(XMLInputFactory factory, byte[] head) throws XMLStreamException {
        XMLStreamReader xml = factory.createXMLStreamReader(new ByteArrayInputStream(head));
        try {
            while (xml.hasNext()) {
                int event = xml.next();
                if (event == XMLStreamConstants.DTD) {
                    throw new XMLStreamException("Document type declarations are not read");
                }
                if (event == XMLStreamConstants.START_ELEMENT) {
                    return suiteCounts(xml);
                }
            }
            throw new XMLStreamException("No root element");
        } finally {
            xml.close();
        }
    }

    private static Counts suiteCounts(XMLStreamReader root) throws XMLStreamException {
        if (!"testsuite".equals(root.getLocalName())) {
            throw new XMLStreamException("Not a test suite: " + root.getLocalName());
        }
        return new Counts(
                count(root, "tests"),
                count(root, "failures") + count(root, "errors"),
                count(root, "skipped"));
    }

    private static long count(XMLStreamReader root, String attribute) throws XMLStreamException {
        String value = root.getAttributeValue(null, attribute);
        if (value == null || !COUNT.matcher(value).matches()) {
            throw new XMLStreamException("No count in " + attribute);
        }
        return Long.parseLong(value);
    }

    private record Counts(long run, long failed, long skipped) {

        static final Counts NONE = new Counts(0, 0, 0);

        Counts plus(Counts other) {
            return new Counts(run + other.run, failed + other.failed, skipped + other.skipped);
        }

        Optional<String> text() {
            if (run == 0) {
                return Optional.empty();
            }
            StringBuilder text = new StringBuilder("tests: ").append(run).append(" run");
            if (failed > 0) {
                text.append(", ").append(failed).append(" failed");
            }
            if (skipped > 0) {
                text.append(", ").append(skipped).append(" skipped");
            }
            return Optional.of(text.toString());
        }
    }
}
