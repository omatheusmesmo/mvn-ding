package dev.omatheusmesmo.mvn.ding;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

public final class AgentDetector {

    public static final String KILO = "kilo";
    public static final String CLAUDE_CODE = "claude-code";
    public static final String OPENCODE = "opencode";
    public static final String CODEX = "codex";
    public static final String CURSOR = "cursor";
    public static final String GEMINI_CLI = "gemini-cli";
    public static final String COPILOT_CLI = "copilot-cli";
    public static final String UNKNOWN = "unknown";

    private static final List<MarkerGroup> SPECIFIC_GROUPS = List.of(
            new MarkerGroup(KILO, "KILO", "KILOCODE_VERSION"),
            new MarkerGroup(CLAUDE_CODE, "CLAUDECODE", "CLAUDE_CODE_ENTRYPOINT"),
            new MarkerGroup(OPENCODE, "OPENCODE", "OPENCODE_SESSION_ID"),
            new MarkerGroup(CODEX, "CODEX_THREAD_ID", "CODEX_SESSION_ID", "CODEX_CI"),
            new MarkerGroup(CURSOR, "CURSOR_AGENT", "CURSOR_CONVERSATION_ID"),
            new MarkerGroup(GEMINI_CLI, "GEMINI_CLI"),
            new MarkerGroup(COPILOT_CLI, "COPILOT_CLI"));

    private static final String DECLARED_AGENT_MARKER = "AI_AGENT";
    private static final String HINTED_AGENT_MARKER = "AGENT";

    private AgentDetector() {
    }

    public static Optional<String> detect(Map<String, String> environment) {
        if (environment == null || environment.isEmpty()) {
            return Optional.empty();
        }

        List<String> matches = SPECIFIC_GROUPS.stream()
                .filter(group -> group.matches(environment))
                .map(MarkerGroup::name)
                .toList();

        if (matches.contains(KILO)) {
            matches = matches.stream()
                    .filter(name -> !OPENCODE.equals(name))
                    .toList();
        }

        if (matches.size() > 1) {
            return Optional.of(UNKNOWN);
        }
        if (matches.size() == 1) {
            return Optional.of(matches.get(0));
        }

        return detectGeneric(environment);
    }

    private static Optional<String> detectGeneric(Map<String, String> environment) {
        Optional<String> declared = genericName(environment, DECLARED_AGENT_MARKER);
        Optional<String> hinted = genericName(environment, HINTED_AGENT_MARKER)
                .filter(AgentDetector::isKnown);
        List<String> names = Stream.concat(declared.stream(), hinted.stream())
                .distinct()
                .toList();

        if (names.isEmpty()) {
            return Optional.empty();
        }
        List<String> identified = names.stream()
                .filter(AgentDetector::isKnown)
                .toList();
        return Optional.of(identified.size() == 1 ? identified.get(0) : UNKNOWN);
    }

    private static Optional<String> genericName(Map<String, String> environment, String marker) {
        return Optional.ofNullable(environment.get(marker))
                .filter(AgentDetector::isPresent)
                .map(AgentDetector::canonical);
    }

    private static boolean isKnown(String name) {
        return !UNKNOWN.equals(name);
    }

    private static String canonical(String value) {
        String name = value.trim().toLowerCase(Locale.ROOT);
        int suffix = name.indexOf('_');
        return switch (suffix < 0 ? name : name.substring(0, suffix)) {
            case KILO -> KILO;
            case CLAUDE_CODE -> CLAUDE_CODE;
            case OPENCODE -> OPENCODE;
            case CODEX -> CODEX;
            case CURSOR -> CURSOR;
            case GEMINI_CLI -> GEMINI_CLI;
            case COPILOT_CLI -> COPILOT_CLI;
            default -> UNKNOWN;
        };
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private record MarkerGroup(String name, List<String> markers) {

        MarkerGroup(String name, String... markers) {
            this(name, List.of(markers));
        }

        boolean matches(Map<String, String> environment) {
            return markers.stream()
                    .anyMatch(marker -> isPresent(environment.get(marker)));
        }
    }
}
