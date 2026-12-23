package dev.omatheusmesmo.mvn.ding;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

public final class MessageFormatter {

    static final String PREFIX = "[mvn-ding] ";
    private static final int LISTED_FAILURES = 3;
    static final int BODY_LINES = 3;
    static final int LINE_WIDTH = 60;

    private final boolean decorated;
    private final Optional<CheckoutIdentity> checkout;
    private final Optional<Personality.Line> line;

    /** @param encoding what the notification tool will receive; text stays plain when it cannot carry the symbols */
    public MessageFormatter(Charset encoding) {
        this.decorated = encoding.newEncoder().canEncode("\u2705\u274C\uD83D\uDC22\u00B7");
        this.checkout = Optional.empty();
        this.line = Optional.empty();
    }

    private MessageFormatter(
            boolean decorated, Optional<CheckoutIdentity> checkout, Optional<Personality.Line> line) {
        this.decorated = decorated;
        this.checkout = checkout;
        this.line = line;
    }

    /** The same formatter, with notifications identifying the checkout. The terminal line does not change. */
    MessageFormatter forCheckout(CheckoutIdentity identity) {
        return new MessageFormatter(decorated, Optional.of(identity), line);
    }

    /**
     * The same formatter, with notifications worded by a personality: its headline replaces the classic one and its
     * note is added when the body has a free line. The terminal line does not change.
     */
    MessageFormatter saying(Optional<Personality.Line> words) {
        return new MessageFormatter(decorated, checkout, words);
    }

    /** Windows receives the text as Unicode; elsewhere process arguments use the system encoding. */
    public static MessageFormatter forSystem(String operatingSystem, String systemEncoding) {
        boolean windows = operatingSystem.toLowerCase(Locale.ROOT).startsWith("windows");
        boolean known = systemEncoding != null && Charset.isSupported(systemEncoding);
        return new MessageFormatter(
                windows ? StandardCharsets.UTF_8 : known ? Charset.forName(systemEncoding) : Charset.defaultCharset());
    }

    public Notification notification(BuildSummary summary) {
        NotificationKind kind = summary.kind();
        return identified(kind, summary.project(), body(summary, kind, moduleCount(summary)));
    }

    /**
     * The full notification. Modules are counted by outcome, and the facts follow in the order trend, command, agent,
     * test totals while the body stays within {@link #BODY_LINES} lines of {@link #LINE_WIDTH} characters; the first fact that
     * does not fit is dropped together with all the less important ones. Failed modules are never dropped for a fact.
     */
    Notification notification(BuildSummary summary, RunFacts facts) {
        NotificationKind kind = summary.kind();
        String body = body(summary, kind, moduleOutcome(summary));
        return identified(kind, summary.project(), withFacts(body, facts.byPriority()));
    }

    private Notification identified(NotificationKind kind, String project, String body) {
        String subject = checkout.flatMap(identity -> identity.label(project))
                .map(label -> project + " (" + label + ")")
                .orElse(project);
        return new Notification(kind, title(subject, kind), withNote(body), checkout.map(CheckoutIdentity::replaceKey));
    }

    private String withNote(String body) {
        return line.flatMap(Personality.Line::note)
                .map(this::carried)
                .filter(note -> !note.isEmpty() && note.length() <= LINE_WIDTH)
                .filter(note -> occupiedLines(List.of(body.split("\n"))) < BODY_LINES)
                .map(note -> body + "\n" + note)
                .orElse(body);
    }

    /** Text from a pack loses what the encoding cannot carry, keeping the base letters of accented ones. */
    private String carried(String text) {
        if (decorated) {
            return text;
        }
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("[^ -~]", "").strip();
    }

    private static int occupiedLines(List<String> lines) {
        return lines.stream()
                .mapToInt(text -> (text.length() + LINE_WIDTH - 1) / LINE_WIDTH)
                .sum();
    }

    private String withFacts(String body, List<String> facts) {
        List<String> lines = new ArrayList<>(List.of(body.split("\n")));
        int occupied = occupiedLines(lines);
        int own = 0;
        for (String fact : facts) {
            String joined = own > 0 ? join(List.of(lines.get(lines.size() - 1), fact)) : "";
            if (own > 0 && joined.length() <= LINE_WIDTH) {
                lines.set(lines.size() - 1, joined);
            } else if (occupied + own < BODY_LINES && fact.length() <= LINE_WIDTH) {
                lines.add(fact);
                own++;
            } else {
                break;
            }
        }
        return String.join("\n", lines);
    }

    /**
     * At most one line, and only for a failed or slow build. A failed build reads as follows, on one line (wrapped here
     * only for width), with every bracketed field omitted when it does not apply and the fields always in this order:
     *
     * <pre>
     * [mvn-ding] project: build failed after duration[: failures]
     *     [; skipped: n][; resume: -rf :artifactId][; cause: "text"]
     * </pre>
     *
     * {@code skipped} is the number of modules that never ran because of the failure. {@code resume} appears for
     * reactors of more than one module and names the first module that failed. {@code cause} is always last and is
     * text quoted from the build, not written by this extension: see {@link FailureCause} for its limits.
     *
     * <p>A slow build that succeeded reads as follows, with the fields in this order:
     *
     * <pre>
     * [mvn-ding] project: build succeeded but was slow after duration (limit duration)
     *     [; slowest modules: module duration, ...][; slowest goals: goal duration, ...]
     * </pre>
     *
     * Each list holds up to three entries, longest first. Modules are listed only for reactors of more than one module.
     * A goal duration is its total across modules, so in a parallel build it can exceed the duration of the build.
     */
    public Optional<String> terminalLine(BuildSummary summary) {
        String result = switch (summary.kind()) {
            case SUCCESS -> null;
            case FAILURE -> "build failed after " + duration(summary.duration())
                    + listedFailures(summary).map(failed -> ": " + failed).orElse("")
                    + recovery(summary);
            case SLOW -> "build succeeded but was slow after " + timeAgainstLimit(summary) + slowness(summary);
        };
        return Optional.ofNullable(result)
                .map(text -> (PREFIX + summary.project() + ": " + text).replaceAll("\\R", " "));
    }

    private static String recovery(BuildSummary summary) {
        StringBuilder fields = new StringBuilder();
        if (summary.skippedModuleCount() > 0) {
            fields.append("; skipped: ").append(summary.skippedModuleCount());
        }
        if (summary.reactorSize() > 1 && !summary.failures().isEmpty()) {
            fields.append("; resume: -rf :").append(summary.failures().get(0).module());
        }
        summary.cause().ifPresent(cause -> fields.append("; cause: \"").append(cause).append('"'));
        return fields.toString();
    }

    private static String slowness(BuildSummary summary) {
        StringBuilder fields = new StringBuilder();
        if (summary.reactorSize() > 1 && !summary.slowestModules().isEmpty()) {
            fields.append("; slowest modules: ")
                    .append(summary.slowestModules().stream()
                            .map(timing -> timing.module() + " " + duration(timing.duration()))
                            .collect(Collectors.joining(", ")));
        }
        if (!summary.slowestGoals().isEmpty()) {
            fields.append("; slowest goals: ")
                    .append(summary.slowestGoals().stream()
                            .map(timing -> timing.goal() + " " + duration(timing.duration()))
                            .collect(Collectors.joining(", ")));
        }
        return fields.toString();
    }

    private String title(String subject, NotificationKind kind) {
        String headline = line.map(words -> carried(words.headline()))
                .filter(words -> !words.isEmpty())
                .orElse(switch (kind) {
                    case SUCCESS -> "Build succeeded";
                    case FAILURE -> "Build failed";
                    case SLOW -> "Slow build";
                });
        String title = join(List.of(subject, headline));
        if (!decorated || !line.map(Personality.Line::emoji).orElse(true)) {
            return title;
        }
        return switch (kind) {
            case SUCCESS -> "\u2705 ";
            case FAILURE -> "\u274C ";
            case SLOW -> "\uD83D\uDC22 ";
        } + title;
    }

    private String body(BuildSummary summary, NotificationKind kind, Optional<String> modules) {
        if (kind == NotificationKind.FAILURE) {
            return failureBody(summary, modules);
        }
        List<String> parts = new ArrayList<>();
        parts.add(kind == NotificationKind.SLOW ? timeAgainstLimit(summary) : duration(summary.duration()));
        modules.ifPresent(parts::add);
        slowest(summary, kind).ifPresent(parts::add);
        return join(parts);
    }

    private static Optional<String> slowest(BuildSummary summary, NotificationKind kind) {
        List<String> entries = new ArrayList<>();
        summary.slowestModules().stream()
                .findFirst()
                .filter(module -> summary.reactorSize() > 1)
                .ifPresent(module -> entries.add(timed(module.module(), module.duration())));
        summary.slowestGoals().stream()
                .findFirst()
                .filter(goal -> kind == NotificationKind.SLOW)
                .ifPresent(goal -> entries.add(timed(goal.goal(), goal.duration())));
        return Optional.of(String.join(", ", entries))
                .filter(listed -> !listed.isEmpty())
                .map(listed -> "slowest: " + listed);
    }

    private static String timed(String name, Duration duration) {
        return name + " (" + duration(duration) + ")";
    }

    private String failureBody(BuildSummary summary, Optional<String> modules) {
        List<String> lines = new ArrayList<>();
        summary.failures().stream()
                .limit(LISTED_FAILURES)
                .forEach(failure -> lines.add(failure.module() + ": " + explain(failure)));
        int hidden = hiddenFailures(summary);
        if (hidden > 0) {
            lines.add("and " + hidden + " more");
        }
        List<String> context = new ArrayList<>();
        context.add("after " + duration(summary.duration()));
        modules.ifPresent(context::add);
        lines.add(join(context));
        return String.join("\n", lines);
    }

    private static String explain(ModuleFailure failure) {
        return failure.goal()
                .map(goal -> {
                    if (failure.testFailure()) {
                        return "tests failed (" + goal + ")";
                    }
                    return switch (goal) {
                        case "compiler:compile" -> "compilation failed (" + goal + ")";
                        case "compiler:testCompile" -> "test compilation failed (" + goal + ")";
                        default -> "failed (" + goal + ")";
                    };
                })
                .orElse("failed");
    }

    private String join(List<String> parts) {
        return String.join(decorated ? " \u00B7 " : " - ", parts);
    }

    private static Optional<String> moduleCount(BuildSummary summary) {
        String skipped = summary.skippedModuleCount() > 0 ? " (" + summary.skippedModuleCount() + " skipped)" : "";
        return Optional.of(summary.reactorSize())
                .filter(count -> count > 1)
                .map(count -> count + " modules" + skipped);
    }

    private static Optional<String> moduleOutcome(BuildSummary summary) {
        if (summary.reactorSize() <= 1) {
            return Optional.empty();
        }
        List<String> counts = new ArrayList<>();
        counts.add(summary.builtModuleCount() + " built");
        if (summary.failedModuleCount() > 0) {
            counts.add(summary.failedModuleCount() + " failed");
        }
        if (summary.skippedModuleCount() > 0) {
            counts.add(summary.skippedModuleCount() + " skipped");
        }
        return Optional.of(String.join(", ", counts));
    }

    private static String timeAgainstLimit(BuildSummary summary) {
        return duration(summary.duration()) + summary.exceededThreshold()
                .map(limit -> " (limit " + duration(limit) + ")")
                .orElse("");
    }

    private static Optional<String> listedFailures(BuildSummary summary) {
        if (summary.failures().isEmpty()) {
            return Optional.empty();
        }
        String listed = summary.failures().stream()
                .limit(LISTED_FAILURES)
                .map(MessageFormatter::describe)
                .collect(Collectors.joining(", "));
        int hidden = hiddenFailures(summary);
        return Optional.of(hidden > 0 ? listed + " and " + hidden + " more" : listed);
    }

    private static int hiddenFailures(BuildSummary summary) {
        return summary.failedModuleCount() - Math.min(LISTED_FAILURES, summary.failures().size());
    }

    private static String describe(ModuleFailure failure) {
        return failure.goal()
                .map(goal -> failure.module() + " (" + (failure.testFailure() ? "tests, " : "") + goal + ")")
                .orElse(failure.module());
    }

    static String duration(Duration duration) {
        if (duration.compareTo(Duration.ofMinutes(1)) < 0) {
            return String.format(Locale.ROOT, "%.1fs", duration.toMillis() / 1000.0);
        }
        String seconds = duration.toSecondsPart() + "s";
        String minutes = duration.toMinutesPart() + "m ";
        return duration.toHours() > 0 ? duration.toHours() + "h " + minutes + seconds : minutes + seconds;
    }
}
