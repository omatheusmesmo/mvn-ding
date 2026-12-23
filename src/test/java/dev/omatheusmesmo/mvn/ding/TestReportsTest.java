package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TestReportsTest {

    private final Instant buildStart = Instant.now().minusSeconds(60);

    @TempDir
    Path directory;

    @Test
    void addsUpSurefireReportsCountingErrorsAsFailed() throws IOException {
        report("app/surefire-reports/TEST-a.xml", 400, 1, 0, 5);
        report("app/surefire-reports/TEST-b.xml", 12, 0, 1, 0);

        assertEquals(Optional.of("tests: 412 run, 2 failed, 5 skipped"), totals("app"));
    }

    @Test
    void readsFailsafeReportsAloneAndTogetherWithSurefireAcrossModules() throws IOException {
        report("web/failsafe-reports/TEST-it.xml", 3, 0, 0, 0);

        assertEquals(Optional.of("tests: 3 run"), totals("web"));

        report("app/surefire-reports/TEST-a.xml", 4, 0, 0, 0);
        report("app/failsafe-reports/TEST-it.xml", 2, 1, 0, 0);

        assertEquals(Optional.of("tests: 9 run, 1 failed"), totals("app", "web"));
    }

    @Test
    void onlyModulesThatRanTestsAreRead() throws IOException {
        report("app/surefire-reports/TEST-a.xml", 4, 0, 0, 0);
        report("untouched/surefire-reports/TEST-b.xml", 100, 0, 0, 0);

        assertEquals(Optional.of("tests: 4 run"), totals("app"));
    }

    @Test
    void reportsFromBeforeTheBuildAreIgnored() throws IOException {
        Path stale = report("app/surefire-reports/TEST-old.xml", 50, 5, 0, 0);
        Files.setLastModifiedTime(stale, FileTime.from(buildStart.minusSeconds(1)));

        assertEquals(Optional.empty(), totals("app"));

        report("app/surefire-reports/TEST-new.xml", 1, 0, 0, 0);

        assertEquals(Optional.of("tests: 1 run"), totals("app"));
    }

    @Test
    void saysNothingWhenNoTestRanOrNoReportExists() throws IOException {
        assertEquals(Optional.empty(), totals("missing"));
        assertEquals(Optional.empty(), totals());

        report("app/surefire-reports/TEST-a.xml", 0, 0, 0, 0);

        assertEquals(Optional.empty(), totals("app"));
    }

    @Test
    void unusableReportsAreLeftOut() throws IOException {
        report("app/surefire-reports/TEST-good.xml", 7, 0, 0, 0);
        write("app/surefire-reports/TEST-cut.xml", "<testsuite tests=\"3\" failures=");
        write("app/surefire-reports/TEST-empty.xml", "");
        write("app/surefire-reports/TEST-other.xml", "<other tests=\"3\" failures=\"0\" errors=\"0\" skipped=\"0\"/>");
        write("app/surefire-reports/TEST-words.xml",
                "<testsuite tests=\"many\" failures=\"0\" errors=\"0\" skipped=\"0\"/>");
        write("app/surefire-reports/TEST-partial.xml", "<testsuite tests=\"3\"/>");
        Files.createDirectories(directory.resolve("app/surefire-reports/TEST-directory.xml"));

        assertEquals(Optional.of("tests: 7 run"), totals("app"));
    }

    @Test
    void documentTypesAndExternalEntitiesAreNeverResolved() throws IOException {
        report("app/surefire-reports/TEST-good.xml", 7, 0, 0, 0);
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            String address = "http://127.0.0.1:" + server.getLocalPort() + "/";
            Path secret = write("secret.txt", "900");
            String suite = "<testsuite tests=\"3\" failures=\"0\" errors=\"0\" skipped=\"0\"";
            write("app/surefire-reports/TEST-dtd.xml",
                    "<!DOCTYPE testsuite SYSTEM \"" + address + "evil.dtd\">" + suite + "/>");
            write("app/surefire-reports/TEST-parameter.xml",
                    "<!DOCTYPE testsuite [<!ENTITY % p SYSTEM \"" + address + "p\"> %p;]>" + suite + "/>");
            write("app/surefire-reports/TEST-entity.xml",
                    "<!DOCTYPE testsuite [<!ENTITY n SYSTEM \"" + secret.toUri() + "\">]>" + suite + ">&n;</testsuite>");

            assertEquals(Optional.of("tests: 7 run"), totals("app"));

            server.setSoTimeout(200);
            assertThrows(SocketTimeoutException.class, server::accept);
        }
    }

    @Test
    void omitsTheTotalsPastTheFileCap() throws IOException {
        for (int index = 0; index < TestReports.MAX_REPORTS; index++) {
            report("app/surefire-reports/TEST-" + index + ".xml", 1, 0, 0, 0);
        }

        assertEquals(Optional.of("tests: " + TestReports.MAX_REPORTS + " run"), totals("app"));

        report("app/failsafe-reports/TEST-one-more.xml", 1, 0, 0, 0);

        assertEquals(Optional.empty(), totals("app"));
    }

    @Test
    void omitsTheTotalsWhenTheBudgetRunsOut() throws IOException {
        report("app/surefire-reports/TEST-a.xml", 1, 0, 0, 0);

        TestReports hurried = new TestReports(() -> directories("app"), buildStart, Duration.ZERO);

        assertEquals(Optional.empty(), hurried.totals());
    }

    private Optional<String> totals(String... modules) {
        return new TestReports(() -> directories(modules), buildStart, Duration.ofSeconds(30)).totals();
    }

    private List<String> directories(String... modules) {
        return List.of(modules).stream()
                .map(module -> directory.resolve(module).toString())
                .toList();
    }

    private Path report(String relative, int tests, int failures, int errors, int skipped) throws IOException {
        return write(relative, """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuite name="a" tests="%d" errors="%d" skipped="%d" failures="%d">
                  <testcase name="one"/>
                </testsuite>
                """.formatted(tests, errors, skipped, failures));
    }

    private Path write(String relative, String content) throws IOException {
        Path file = directory.resolve(relative);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }
}
