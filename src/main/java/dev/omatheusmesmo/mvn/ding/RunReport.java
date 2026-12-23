package dev.omatheusmesmo.mvn.ding;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * What is known about a run before it ends. Composing the notification is the only time the history is touched and the
 * test reports are read.
 */
record RunReport(
        DingConfig config,
        Path projectRoot,
        List<String> goals,
        List<String> profiles,
        Optional<String> agent,
        CheckoutIdentity checkout,
        Voice voice,
        TestReports tests) {

    static final int MAX_COMMAND_LENGTH = 40;

    private static final String SHORTENED = "...";

    RunReport {
        goals = List.copyOf(goals);
        profiles = List.copyOf(profiles);
    }

    Notification notification(
            MessageFormatter formatter, BuildSummary summary, Map<String, String> environment, String userHome) {
        RunHistory.Trend trend = config.history()
                ? new RunHistory(BundledAssets.cacheDirectory(environment, userHome), projectRoot)
                        .record(summary, signature())
                : RunHistory.Trend.NONE;
        MessageFormatter identified = formatter.forCheckout(checkout).saying(voice.line(summary, trend.kind()));
        if (config.detail() == DingDetail.SHORT) {
            return identified.notification(summary);
        }
        return identified.notification(
                summary,
                new RunFacts(
                        command(),
                        agent.filter(name -> !AgentDetector.UNKNOWN.equals(name)),
                        trend.text(),
                        tests.totals()));
    }

    /** Goals and profiles come from the command line and settings, so they are cleaned like any other input. */
    private Optional<String> command() {
        List<String> words = new ArrayList<>();
        goals.forEach(goal -> words.add(shortGoal(goal)));
        if (!profiles.isEmpty()) {
            words.add("-P" + String.join(",", profiles));
        }
        return FailureCause.sanitise(String.join(" ", words)).map(RunReport::cap);
    }

    private String signature() {
        return String.join(" ", goals) + " -P" + profiles.stream().sorted().collect(Collectors.joining(","));
    }

    private static String shortGoal(String goal) {
        String[] coordinates = goal.split(":");
        return coordinates.length < 3
                ? goal
                : BuildEventListener.shortName(coordinates[1]) + ":" + coordinates[coordinates.length - 1];
    }

    private static String cap(String command) {
        if (command.length() <= MAX_COMMAND_LENGTH) {
            return command;
        }
        int end = MAX_COMMAND_LENGTH - SHORTENED.length();
        if (Character.isHighSurrogate(command.charAt(end - 1))) {
            end--;
        }
        return command.substring(0, end) + SHORTENED;
    }
}
