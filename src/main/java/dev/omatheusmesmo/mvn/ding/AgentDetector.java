package dev.omatheusmesmo.mvn.ding;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;

public final class AgentDetector {

    public static final String KILO = "kilo";
    public static final String CLAUDE_CODE = "claude-code";
    public static final String OPENCODE = "opencode";
    public static final String CODEX = "codex";
    public static final String CURSOR = "cursor";
    public static final String GEMINI_CLI = "gemini-cli";
    public static final String COPILOT_CLI = "copilot-cli";
    public static final String GOOSE = "goose";
    public static final String JUNIE = "junie";
    public static final String ANTIGRAVITY = "antigravity";
    public static final String PI = "pi";
    public static final String AMAZON_Q = "amazon-q";
    public static final String MISTRAL_VIBE = "mistral-vibe";
    public static final String GROK_BUILD = "grok-build";
    public static final String WINDSURF = "windsurf";
    public static final String WARP = "warp";
    public static final String CLINE = "cline";
    public static final String AMP = "amp";
    public static final String QWEN_CODE = "qwen-code";
    public static final String CRUSH = "crush";
    public static final String AUGGIE = "auggie";
    public static final String KIRO = "kiro";
    public static final String QODER = "qoder";
    public static final String OPENHANDS = "openhands";
    public static final String DEVIN = "devin";
    public static final String OPENCLAW = "openclaw";
    public static final String COPILOT_VSCODE = "copilot-vscode";
    public static final String AIDER = "aider";
    public static final String CONTINUE = "continue";
    public static final String TRAE_AGENT = "trae-agent";
    public static final String UNKNOWN = "unknown";

    public static final String OVERRIDE_PROPERTY = "ding.agent";

    private static final String OVERRIDE_VARIABLE = "MVN_DING_AGENT";
    private static final String NO_AGENT = "none";
    private static final Pattern OVERRIDE_NAME = Pattern.compile("[a-z0-9._-]{1,64}");
    private static final String DECLARED_AGENT_MARKER = "AI_AGENT";
    private static final String HINTED_AGENT_MARKER = "AGENT";

    private AgentDetector() {
    }

    public static Optional<String> detect(Map<String, String> environment) {
        return detect(environment, null);
    }

    public static Optional<String> detect(Map<String, String> environment, String override) {
        return detect(environment, override, Optional::empty);
    }

    /**
     * Detects the agent running the build. The first answer wins: the override (argument, then
     * {@code MVN_DING_AGENT}), a registered name in {@code AI_AGENT}, the vendor markers, a
     * registered name in {@code AGENT}, any other {@code AI_AGENT} value, and finally the answer of
     * {@code ancestry}, which is asked only when nothing before it decided.
     */
    public static Optional<String> detect(
            Map<String, String> environment, String override, Supplier<Optional<String>> ancestry) {
        Map<String, String> variables = environment == null ? Map.of() : environment;
        Optional<String> overridden = overrideName(override)
                .or(() -> overrideName(variables.get(OVERRIDE_VARIABLE)));
        if (overridden.isPresent()) {
            return overridden.filter(name -> !NO_AGENT.equals(name));
        }
        return registeredName(variables, DECLARED_AGENT_MARKER)
                .or(() -> vendorName(variables))
                .or(() -> registeredName(variables, HINTED_AGENT_MARKER))
                .or(() -> unnamedAgent(variables))
                .or(ancestry);
    }

    private static Optional<String> overrideName(String value) {
        return Optional.ofNullable(value)
                .map(AgentDetector::normalize)
                .filter(name -> OVERRIDE_NAME.matcher(name).matches());
    }

    private static Optional<String> registeredName(Map<String, String> environment, String marker) {
        return Optional.ofNullable(environment.get(marker))
                .map(AgentDetector::withoutVersionSuffix)
                .filter(AgentRegistry::isRegistered);
    }

    /** Markers of two different agents mean one launched the other, and they do not say which. */
    private static Optional<String> vendorName(Map<String, String> environment) {
        List<String> names = AgentRegistry.markedIn(environment);
        return names.size() > 1 ? Optional.of(UNKNOWN) : names.stream().findFirst();
    }

    private static Optional<String> unnamedAgent(Map<String, String> environment) {
        return Optional.ofNullable(environment.get(DECLARED_AGENT_MARKER))
                .filter(value -> !value.isBlank())
                .map(value -> UNKNOWN);
    }

    private static String withoutVersionSuffix(String value) {
        String name = normalize(value);
        int suffix = name.indexOf('_');
        return suffix < 0 ? name : name.substring(0, suffix);
    }

    private static String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
