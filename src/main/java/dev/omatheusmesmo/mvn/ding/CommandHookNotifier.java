package dev.omatheusmesmo.mvn.ding;

import java.time.Duration;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs the program the user configured, without a shell and without waiting for it. Build data is passed only through
 * environment variables, because it is untrusted text that must never become part of a command line. Every variable is
 * set, empty when unknown, so that a value inherited from the environment of the build is never mistaken for one.
 */
public final class CommandHookNotifier implements Notifier {

    static final String OUTCOME_VARIABLE = "MVN_DING_OUTCOME";
    static final String PROJECT_VARIABLE = "MVN_DING_PROJECT";
    static final String DURATION_VARIABLE = "MVN_DING_DURATION_SECONDS";
    static final String BUILT_VARIABLE = "MVN_DING_MODULES_BUILT";
    static final String FAILED_VARIABLE = "MVN_DING_MODULES_FAILED";
    static final String SKIPPED_VARIABLE = "MVN_DING_MODULES_SKIPPED";
    static final String FAILED_MODULES_VARIABLE = "MVN_DING_FAILED_MODULES";
    static final String CAUSE_VARIABLE = "MVN_DING_CAUSE";
    static final String GOALS_VARIABLE = "MVN_DING_GOALS";
    static final String AGENT_VARIABLE = "MVN_DING_AGENT";
    static final String CHECKOUT_VARIABLE = "MVN_DING_CHECKOUT";
    static final String DIRECTORY_VARIABLE = "MVN_DING_PROJECT_DIR";

    private static final Logger LOGGER = LoggerFactory.getLogger(CommandHookNotifier.class);
    private static final String BODY_LINE_SEPARATOR = " | ";

    private final CommandRunner runner;
    private final List<String> command;
    private final Map<String, String> facts;

    private CommandHookNotifier(CommandRunner runner, List<String> command, Map<String, String> facts) {
        this.runner = runner;
        this.command = command;
        this.facts = facts;
    }

    /** The hook to run for this build, if one is configured and its filters accept the build. */
    static Optional<Notifier> forBuild(
            RunReport report, BuildSummary summary, Map<String, String> environment, CommandRunner runner) {
        Settings settings = report.config().commandHook();
        if (settings.command().isEmpty() || !accepts(settings, summary)) {
            return Optional.empty();
        }
        if ("true".equalsIgnoreCase(environment.get("CI")) && report.config().mode() != DingMode.ON) {
            LOGGER.debug("mvn-ding: command hook skipped: CI=true (ding.mode=on runs it anyway)");
            return Optional.empty();
        }
        Optional<List<String>> command = ArgumentSplitter.split(settings.command().get());
        if (command.isEmpty()) {
            LOGGER.debug("mvn-ding: command hook skipped: ding.command has an unclosed quote");
        }
        return command.filter(arguments -> !arguments.isEmpty())
                .map(arguments -> new CommandHookNotifier(runner, arguments, facts(report, summary)));
    }

    @Override
    public void send(Notification notification) {
        Map<String, String> variables = new HashMap<>(facts);
        variables.put(WindowsNotifier.TITLE_VARIABLE, clean(notification.title()));
        variables.put(WindowsNotifier.BODY_VARIABLE, singleLine(notification.body()));
        if (!runner.launch(command, variables)) {
            LOGGER.debug("The command hook could not be started");
        }
    }

    private static boolean accepts(Settings settings, BuildSummary summary) {
        boolean longEnough = settings.after()
                .map(minimum -> summary.duration().compareTo(minimum) >= 0)
                .orElse(true);
        return longEnough && settings.on().contains(summary.kind());
    }

    private static Map<String, String> facts(RunReport report, BuildSummary summary) {
        String failedModules = summary.failures().stream()
                .map(failure -> clean(failure.module()))
                .collect(Collectors.joining(","));
        return Map.ofEntries(
                Map.entry(OUTCOME_VARIABLE, summary.kind().name().toLowerCase(Locale.ROOT)),
                Map.entry(PROJECT_VARIABLE, clean(summary.project())),
                Map.entry(DURATION_VARIABLE, Long.toString(summary.duration().toSeconds())),
                Map.entry(BUILT_VARIABLE, Integer.toString(summary.builtModuleCount())),
                Map.entry(FAILED_VARIABLE, Integer.toString(summary.failedModuleCount())),
                Map.entry(SKIPPED_VARIABLE, Integer.toString(summary.skippedModuleCount())),
                Map.entry(FAILED_MODULES_VARIABLE, clean(failedModules)),
                Map.entry(CAUSE_VARIABLE, clean(summary.cause().orElse(""))),
                Map.entry(GOALS_VARIABLE, clean(String.join(" ", report.goals()))),
                Map.entry(AGENT_VARIABLE, clean(report.agent().orElse(""))),
                Map.entry(CHECKOUT_VARIABLE, clean(report.checkout().label(summary.project()).orElse(""))),
                Map.entry(DIRECTORY_VARIABLE, intact(report.projectRoot().toAbsolutePath().toString())));
    }

    private static String clean(String value) {
        return FailureCause.sanitise(value).orElse("");
    }

    private static String singleLine(String body) {
        return clean(body.lines()
                .map(CommandHookNotifier::clean)
                .filter(line -> !line.isEmpty())
                .collect(Collectors.joining(BODY_LINE_SEPARATOR)));
    }

    /** A shortened or altered path would point somewhere else, so it is passed whole or not at all. */
    private static String intact(String path) {
        return clean(path).equals(path) ? path : "";
    }

    /** What the user configured: the command line, the results it runs for and the shortest build it runs for. */
    public record Settings(Optional<String> command, Set<NotificationKind> on, Optional<Duration> after) {

        static final Settings NONE =
                new Settings(Optional.empty(), EnumSet.allOf(NotificationKind.class), Optional.empty());

        public Settings {
            on = Set.copyOf(on);
        }
    }
}
