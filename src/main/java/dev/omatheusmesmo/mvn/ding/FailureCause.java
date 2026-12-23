package dev.omatheusmesmo.mvn.ding;

import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.maven.lifecycle.LifecycleExecutionException;
import org.apache.maven.model.building.ModelProblem;
import org.apache.maven.plugin.PluginManagerException;
import org.apache.maven.project.ProjectBuildingException;

/**
 * Turns a build exception into one short line of text. Exception messages carry compiler, test and plugin output, so
 * they are treated as untrusted data: the result has no line breaks, control or format characters, or double quotes,
 * and never exceeds {@link #MAX_LENGTH} characters.
 */
final class FailureCause {

    static final int MAX_LENGTH = 200;
    static final String TRUNCATED = "...[truncated]";

    private static final int MAX_SCANNED = 4000;
    private static final int MAX_WRAPPERS = 8;
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");
    private static final Pattern ANSI = Pattern.compile("(?:\\u001B\\[|\\u009B)[0-?]*[ -/]*[@-~]"
            + "|\\u001B\\][^\\u0007\\u001B\\r\\n]*(?:\\u0007|\\u001B\\\\)?"
            + "|\\u001B[ -/]*[0-~]");
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern UNPRINTABLE = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Cs}]");

    private FailureCause() {
    }

    /** The exception type stands in for a message that has nothing printable. */
    static Optional<String> of(Throwable failure) {
        if (failure == null) {
            return Optional.empty();
        }
        Throwable cause = unwrap(failure);
        return sanitise(message(cause)).or(() -> sanitise(cause.getClass().getSimpleName()));
    }

    static Optional<String> sanitise(String text) {
        if (text == null) {
            return Optional.empty();
        }
        return LINE_BREAK.splitAsStream(text)
                .map(FailureCause::clean)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .map(FailureCause::cap);
    }

    /** Skips the wrappers whose own message only repeats which goal and module failed. */
    private static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; depth < MAX_WRAPPERS; depth++) {
            boolean wrapper = current instanceof LifecycleExecutionException
                    || current instanceof PluginManagerException;
            if (!wrapper || current.getCause() == null) {
                break;
            }
            current = current.getCause();
        }
        return current;
    }

    /** An unreadable POM opens its message with a generic heading, so its first serious problem is read instead. */
    private static String message(Throwable cause) {
        if (cause instanceof ProjectBuildingException building && building.getResults() != null) {
            return building.getResults().stream()
                    .flatMap(result -> result.getProblems().stream())
                    .filter(problem -> problem.getSeverity() != ModelProblem.Severity.WARNING)
                    .map(ModelProblem::getMessage)
                    .findFirst()
                    .orElse(cause.getMessage());
        }
        return cause.getMessage();
    }

    private static String clean(String line) {
        String scanned = line.length() > MAX_SCANNED ? line.substring(0, MAX_SCANNED) : line;
        String spaced = SPACES.matcher(ANSI.matcher(scanned).replaceAll("")).replaceAll(" ");
        return UNPRINTABLE.matcher(spaced).replaceAll("").replace('"', '\'').strip();
    }

    private static String cap(String line) {
        if (line.length() <= MAX_LENGTH) {
            return line;
        }
        int end = MAX_LENGTH - TRUNCATED.length();
        if (Character.isHighSurrogate(line.charAt(end - 1))) {
            end--;
        }
        return line.substring(0, end) + TRUNCATED;
    }
}
