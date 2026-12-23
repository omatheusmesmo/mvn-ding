package dev.omatheusmesmo.mvn.ding;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Splits a configured command line into arguments without a shell. Whitespace separates arguments. Single and double
 * quotes group text, and adjacent quoted and unquoted text forms one argument. Inside double quotes a backslash escapes
 * a double quote or another backslash; everywhere else it is an ordinary character, so Windows paths need no escaping.
 * Nothing is expanded.
 */
final class ArgumentSplitter {

    private static final char NONE = 0;

    private ArgumentSplitter() {
    }

    /** Returns no arguments for blank input, and nothing at all when a quote is left open. */
    static Optional<List<String>> split(String line) {
        List<String> arguments = new ArrayList<>();
        StringBuilder argument = new StringBuilder();
        boolean started = false;
        char quote = NONE;
        for (int index = 0; index < line.length(); index++) {
            char current = line.charAt(index);
            if (current == quote) {
                quote = NONE;
            } else if (quote == '"' && escapes(line, index)) {
                argument.append(line.charAt(++index));
            } else if (quote != NONE) {
                argument.append(current);
            } else if (current == '\'' || current == '"') {
                quote = current;
                started = true;
            } else if (!Character.isWhitespace(current)) {
                argument.append(current);
                started = true;
            } else if (started) {
                arguments.add(argument.toString());
                argument.setLength(0);
                started = false;
            }
        }
        if (quote != NONE) {
            return Optional.empty();
        }
        if (started) {
            arguments.add(argument.toString());
        }
        return Optional.of(List.copyOf(arguments));
    }

    private static boolean escapes(String line, int index) {
        if (line.charAt(index) != '\\' || index + 1 == line.length()) {
            return false;
        }
        char next = line.charAt(index + 1);
        return next == '"' || next == '\\';
    }
}
