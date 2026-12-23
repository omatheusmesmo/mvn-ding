package dev.omatheusmesmo.mvn.ding;

import java.io.File;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import javax.inject.Named;
import javax.inject.Singleton;

import org.apache.maven.AbstractMavenLifecycleParticipant;
import org.apache.maven.execution.MavenExecutionRequest;
import org.apache.maven.execution.MavenSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Named
@Singleton
public class DingLifecycleParticipant extends AbstractMavenLifecycleParticipant {

    private static final Logger LOGGER = LoggerFactory.getLogger(DingLifecycleParticipant.class);
    private static final String CONFIGURATION_FILE = ".mvn/ding.properties";
    private static final String USER_CONFIGURATION_FILE = ".m2/ding.properties";
    private static final Duration COMMAND_BUDGET = Duration.ofSeconds(1);
    private static final Duration DELIVERY_DEADLINE = COMMAND_BUDGET.plusMillis(200);

    private BuildEventListener listener;

    @Override
    public void afterSessionStart(MavenSession session) {
        listener = null;
        safely(() -> attach(session.getRequest()));
    }

    @Override
    public void afterSessionEnd(MavenSession session) {
        safely(() -> finish(session.getResult().hasExceptions()));
    }

    /** Publishes the summary of a build that has not reported its end yet. Safe to call more than once. */
    void finish(boolean failed, Throwable... causes) {
        BuildEventListener current = listener;
        listener = null;
        if (current != null) {
            safely(() -> current.complete(failed, causes));
        }
    }

    private void attach(MavenExecutionRequest request) {
        long started = System.nanoTime();
        Map<String, String> environment = System.getenv();
        Optional<String> agent = AgentDetector.detect(
                environment,
                request.getUserProperties().getProperty(AgentDetector.OVERRIDE_PROPERTY),
                ProcessAncestry::detect);
        DingConfig config = DingConfigLoader.load(
                configurationFile(request),
                userConfigurationFile(),
                environment,
                request.getUserProperties(),
                agent);
        DeliveryPlan plan = DeliveryPlan.of(config, agent);
        LOGGER.debug("mvn-ding: agent {}, {}", agent.orElse("none"), plan);
        if (plan.silent()) {
            return;
        }
        EventAggregator aggregator =
                new EventAggregator(System::nanoTime, config.slowBuildThreshold(), directoryName(request));
        boolean forced = config.mode() == DingMode.ON;
        Path root = rootDirectory(request);
        RunReport report = new RunReport(
                config,
                root,
                request.getGoals(),
                request.getActiveProfiles(),
                agent,
                CheckoutIdentity.read(root),
                Voice.of(Personality.load(config.personality(), root)),
                new TestReports(aggregator::testedBuildDirectories, Instant.now()));
        listener = new BuildEventListener(
                request.getExecutionListener(), aggregator, summary -> publish(summary, plan, forced, report));
        request.setExecutionListener(listener);
        LOGGER.debug("mvn-ding ready in {} microseconds", (System.nanoTime() - started) / 1000);
    }

    private static void publish(BuildSummary summary, DeliveryPlan plan, boolean forced, RunReport report) {
        String operatingSystem = System.getProperty("os.name");
        MessageFormatter formatter =
                MessageFormatter.forSystem(operatingSystem, System.getProperty("sun.jnu.encoding"));
        if (plan.terminal()) {
            formatter.terminalLine(summary).ifPresent(line -> LOGGER.warn("{}", line));
        }
        if (plan.desktopFor(summary.duration())) {
            CommandRunner runner = new ProcessCommandRunner(COMMAND_BUDGET);
            List<Notifier> desktop = DesktopNotifiers.forOperatingSystem(
                    operatingSystem,
                    runner,
                    plan.sound(),
                    System.getenv(),
                    System.getProperty("user.home"),
                    forced);
            List<Notifier> channels = Stream.concat(
                            CommandHookNotifier.forBuild(report, summary, System.getenv(), runner).stream(),
                            desktop.stream())
                    .toList();
            if (!channels.isEmpty()) {
                new NotificationDispatcher(DELIVERY_DEADLINE)
                        .dispatch(
                                channels,
                                report.notification(
                                        formatter, summary, System.getenv(), System.getProperty("user.home")));
            }
        }
    }

    private static String directoryName(MavenExecutionRequest request) {
        Path name = new File(request.getBaseDirectory()).getAbsoluteFile().toPath().normalize().getFileName();
        return name == null ? "Maven" : name.toString();
    }

    private static Path configurationFile(MavenExecutionRequest request) {
        return rootDirectory(request).resolve(CONFIGURATION_FILE);
    }

    private static Path userConfigurationFile() {
        return Path.of(System.getProperty("user.home"), USER_CONFIGURATION_FILE);
    }

    private static Path rootDirectory(MavenExecutionRequest request) {
        return Objects.requireNonNullElseGet(
                        request.getMultiModuleProjectDirectory(), () -> new File(request.getBaseDirectory()))
                .toPath();
    }

    private static void safely(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.debug("mvn-ding disabled after an internal problem", e);
        }
    }
}
