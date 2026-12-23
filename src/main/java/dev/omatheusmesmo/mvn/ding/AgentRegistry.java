package dev.omatheusmesmo.mvn.ding;

import static dev.omatheusmesmo.mvn.ding.AgentDetector.AMAZON_Q;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.AMP;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.ANTIGRAVITY;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.AUGGIE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CLAUDE_CODE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CLINE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CODEX;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.COPILOT_CLI;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.COPILOT_VSCODE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CRUSH;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CURSOR;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.DEVIN;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.GEMINI_CLI;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.GOOSE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.GROK_BUILD;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.JUNIE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.KILO;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.KIRO;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.MISTRAL_VIBE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.OPENCLAW;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.OPENCODE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.OPENHANDS;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.PI;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.QODER;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.QWEN_CODE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.WARP;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.WINDSURF;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** The agents this extension knows about, each with the environment variables that reveal it. */
final class AgentRegistry {

    static final List<Agent> AGENTS = List.of(
            agent(KILO, "KILO", "KILOCODE_VERSION").superseding(OPENCODE),
            agent(CLAUDE_CODE, "CLAUDECODE", "CLAUDE_CODE_ENTRYPOINT"),
            agent(OPENCODE, "OPENCODE", "OPENCODE_SESSION_ID"),
            agent(CODEX, "CODEX_THREAD_ID", "CODEX_SESSION_ID", "CODEX_CI"),
            agent(CURSOR, "CURSOR_AGENT", "CURSOR_CONVERSATION_ID"),
            agent(GEMINI_CLI, "GEMINI_CLI"),
            agent(COPILOT_CLI, "COPILOT_CLI").superseding(COPILOT_VSCODE),
            agent(GOOSE, "GOOSE_TERMINAL"),
            agent(JUNIE, "JUNIE_SHIM_PATH"),
            agent(ANTIGRAVITY, "ANTIGRAVITY_AGENT"),
            agent(PI, "PI_CODING_AGENT"),
            agent(AMAZON_Q, "AWS_EXECUTION_ENV").requiring(value -> value.contains("AmazonQ-For-CLI")),
            agent(MISTRAL_VIBE, "VIBE_SESSION"),
            agent(GROK_BUILD, "GROK_AGENT").requiring("1"::equals),
            agent(WINDSURF, "WINDSURF_CASCADE_TERMINAL"),
            agent(WARP, "OZ_HARNESS").requiring("oz"::equals),
            agent(CLINE, "CLINE_ACTIVE", "CLINE_WRAPPER_PATH")
                    .requiring(value -> value.equals("true") || value.contains("cline")),
            agent(AMP, "AMP_CURRENT_THREAD_ID").superseding(CLAUDE_CODE),
            agent(QWEN_CODE, "QWEN_CODE").requiring("1"::equals),
            agent(CRUSH, "CRUSH").requiring("1"::equals),
            agent(AUGGIE, "AUGMENT_AGENT").requiring("1"::equals),
            agent(KIRO, "AGENT_CONTEXT_OUT", "AGENT_DISPLAY_OUT").superseding(AMAZON_Q),
            agent(QODER, "QODER_AGENT"),
            agent(OPENHANDS, "AI_AGENT").requiring("openhands"::equals),
            agent(DEVIN, "AI_AGENT").requiring(value -> value.startsWith("devin_")),
            agent(OPENCLAW, "OPENCLAW_SHELL").requiring("exec"::equals),
            agent(COPILOT_VSCODE, "COPILOT_AGENT").requiring("1"::equals));

    private AgentRegistry() {
    }

    static boolean isRegistered(String name) {
        return AGENTS.stream().anyMatch(agent -> agent.name().equals(name));
    }

    /** Names of the agents whose markers are set, without those that another marked agent supersedes. */
    static List<String> markedIn(Map<String, String> environment) {
        List<Agent> marked = AGENTS.stream()
                .filter(agent -> agent.isMarkedIn(environment))
                .toList();
        Set<String> superseded = marked.stream()
                .flatMap(agent -> agent.supersedes().stream())
                .collect(Collectors.toSet());
        return marked.stream()
                .map(Agent::name)
                .filter(name -> !superseded.contains(name))
                .toList();
    }

    private static Agent agent(String name, String... markers) {
        return new Agent(name, List.of(markers), value -> true, Set.of());
    }

    record Agent(String name, List<String> markers, Predicate<String> accepts, Set<String> supersedes) {

        Agent superseding(String... others) {
            return new Agent(name, markers, accepts, Set.of(others));
        }

        /** For a variable that others also set, only a value this accepts reveals the agent. */
        Agent requiring(Predicate<String> accepted) {
            return new Agent(name, markers, accepted, supersedes);
        }

        boolean isMarkedIn(Map<String, String> environment) {
            return markers.stream()
                    .map(environment::get)
                    .anyMatch(value -> value != null && !value.isBlank() && accepts.test(value));
        }
    }
}
