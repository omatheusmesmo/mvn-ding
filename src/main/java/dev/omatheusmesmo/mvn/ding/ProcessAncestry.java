package dev.omatheusmesmo.mvn.ding;

import static dev.omatheusmesmo.mvn.ding.AgentDetector.AIDER;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CLINE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.CONTINUE;
import static dev.omatheusmesmo.mvn.ding.AgentDetector.TRAE_AGENT;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Recognises agents that set no environment variable by the programs the build descends from.
 * Only the programs of agents are listed, never a terminal, an editor or an IDE.
 */
final class ProcessAncestry {

    static final int MAX_ANCESTORS = 12;

    private static final Logger LOGGER = LoggerFactory.getLogger(ProcessAncestry.class);

    private static final List<Program> PROGRAMS = List.of(
            new Program(
                    AIDER,
                    Set.of("aider"),
                    Runtime.PYTHON,
                    Set.of("aider"),
                    Set.of("aider", "aider.main"),
                    Set.of("/site-packages/aider/")),
            new Program(
                    CONTINUE,
                    Set.of(),
                    Runtime.JAVASCRIPT,
                    Set.of(),
                    Set.of(),
                    Set.of("/node_modules/@continuedev/cli/")),
            new Program(
                    CLINE,
                    Set.of("cline"),
                    Runtime.JAVASCRIPT,
                    Set.of("cline"),
                    Set.of(),
                    Set.of("/node_modules/cline/bin/", "/node_modules/@cline/cli/")),
            new Program(
                    TRAE_AGENT,
                    Set.of("trae-cli"),
                    Runtime.PYTHON,
                    Set.of("trae-cli"),
                    Set.of("trae_agent.cli"),
                    Set.of("/site-packages/trae_agent/")));

    private ProcessAncestry() {
    }

    /** The agent among the ancestors of this JVM, or empty when there is none or they cannot be read. */
    static Optional<String> detect() {
        try {
            return recognise(Ancestors::new);
        } catch (RuntimeException e) {
            LOGGER.debug("mvn-ding could not read the process ancestry", e);
            return Optional.empty();
        }
    }

    /**
     * The first agent in a chain that starts at the parent process, looking at a bounded number of
     * them. Loops instead of streams keep the first call, the only one of a session, cheap.
     */
    static Optional<String> recognise(Iterable<Ancestor> ancestors) {
        Iterator<Ancestor> chain = ancestors.iterator();
        for (int seen = 0; seen < MAX_ANCESTORS && chain.hasNext(); seen++) {
            Optional<String> agent = agentOf(chain.next());
            if (agent.isPresent()) {
                return agent;
            }
        }
        return Optional.empty();
    }

    private static Optional<String> agentOf(Ancestor ancestor) {
        String name = programName(ancestor.executable());
        for (Program program : PROGRAMS) {
            if (program.runsAs(name, ancestor.arguments())) {
                return Optional.of(program.agent());
            }
        }
        return Optional.empty();
    }

    private static Ancestor describe(ProcessHandle process) {
        ProcessHandle.Info info = process.info();
        String executable = info.command().orElse("");
        String[] arguments = info.arguments().orElse(new String[0]);
        return new Ancestor(executable, withLinkedScriptResolved(executable, Arrays.asList(arguments)));
    }

    /** Package managers start a script through a link whose path does not name its package. */
    static List<String> withLinkedScriptResolved(String executable, List<String> arguments) {
        Runtime runtime = Runtime.of(programName(executable));
        OptionalInt script = runtime == null ? OptionalInt.empty() : runtime.scriptIndex(arguments);
        if (script.isEmpty()) {
            return arguments;
        }
        List<String> resolved = new ArrayList<>(arguments);
        resolved.set(script.getAsInt(), realPath(arguments.get(script.getAsInt())));
        return resolved;
    }

    private static String realPath(String argument) {
        try {
            Path path = Path.of(argument);
            return path.isAbsolute() ? path.toRealPath().toString() : argument;
        } catch (IOException | InvalidPathException e) {
            LOGGER.debug("mvn-ding could not resolve {}", argument, e);
            return argument;
        }
    }

    private static String programName(String path) {
        String name = fileName(path).toLowerCase(Locale.ROOT);
        return name.endsWith(".exe") ? name.substring(0, name.length() - ".exe".length()) : name;
    }

    private static String fileName(String path) {
        String unified = path.replace('\\', '/');
        return unified.substring(unified.lastIndexOf('/') + 1);
    }

    record Ancestor(String executable, List<String> arguments) {
    }

    /** The processes this JVM descends from, nearest first, stopping before process 1. */
    private static final class Ancestors implements Iterator<Ancestor> {

        private Optional<ProcessHandle> next = ProcessHandle.current().parent();

        @Override
        public boolean hasNext() {
            return next.isPresent() && next.get().pid() > 1;
        }

        @Override
        public Ancestor next() {
            ProcessHandle process = next.orElseThrow(NoSuchElementException::new);
            next = process.parent();
            return describe(process);
        }
    }

    private enum Runtime {
        PYTHON, JAVASCRIPT;

        private static final Set<String> JAVASCRIPT_PROGRAMS = Set.of("node", "bun", "deno");
        private static final Set<String> INLINE_CODE_OPTIONS = Set.of("-c", "-e", "-p", "--eval", "--print");

        static Runtime of(String programName) {
            if (isPython(programName)) {
                return PYTHON;
            }
            return JAVASCRIPT_PROGRAMS.contains(programName) ? JAVASCRIPT : null;
        }

        private static boolean isPython(String programName) {
            if (!programName.startsWith("python")) {
                return false;
            }
            for (int index = "python".length(); index < programName.length(); index++) {
                char character = programName.charAt(index);
                if (character != '.' && (character < '0' || character > '9')) {
                    return false;
                }
            }
            return true;
        }

        /** Where the script or the module of {@code -m} is, if the interpreter was given one. */
        OptionalInt scriptIndex(List<String> arguments) {
            for (int index = 0; index < arguments.size(); index++) {
                String argument = arguments.get(index);
                if (this == PYTHON && argument.equals("-m")) {
                    return index + 1 < arguments.size() ? OptionalInt.of(index + 1) : OptionalInt.empty();
                }
                if (INLINE_CODE_OPTIONS.contains(argument)) {
                    return OptionalInt.empty();
                }
                if (!argument.startsWith("-") && !(this == JAVASCRIPT && argument.equals("run"))) {
                    return OptionalInt.of(index);
                }
            }
            return OptionalInt.empty();
        }
    }

    private record Program(
            String agent,
            Set<String> executables,
            Runtime runtime,
            Set<String> scripts,
            Set<String> modules,
            Set<String> packagePaths) {

        boolean runsAs(String programName, List<String> arguments) {
            return executables.contains(programName) || Runtime.of(programName) == runtime && isStartedBy(arguments);
        }

        private boolean isStartedBy(List<String> arguments) {
            OptionalInt index = runtime.scriptIndex(arguments);
            if (index.isEmpty()) {
                return false;
            }
            String target = arguments.get(index.getAsInt()).replace('\\', '/');
            if (index.getAsInt() > 0 && arguments.get(index.getAsInt() - 1).equals("-m")) {
                return modules.contains(target);
            }
            return target.contains("/") && scripts.contains(fileName(target)) || isInPackage(target);
        }

        private boolean isInPackage(String target) {
            for (String packagePath : packagePaths) {
                if (target.contains(packagePath)) {
                    return true;
                }
            }
            return false;
        }
    }
}
