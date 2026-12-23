package dev.omatheusmesmo.mvn.ding;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Which checkout a build runs in, so that builds of the same project in several git worktrees can be told apart. The
 * branch is read from the {@code .git} metadata without running git. A detached HEAD gives a short commit id, and
 * anything that cannot be read leaves only the checkout directory name.
 */
final class CheckoutIdentity {

    static final int MAX_LABEL_LENGTH = 40;
    static final int MAX_READ_BYTES = 4096;

    private static final Logger LOGGER = LoggerFactory.getLogger(CheckoutIdentity.class);
    private static final String GIT_DIRECTORY_POINTER = "gitdir: ";
    private static final String BRANCH_POINTER = "ref: refs/heads/";
    private static final String REFTABLE_PLACEHOLDER = ".invalid";
    private static final String SHORTENED = "...";
    private static final int SHORT_COMMIT_LENGTH = 7;
    private static final Pattern COMMIT = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");
    private static final Pattern UNPRINTABLE = Pattern.compile("[\\p{C}\\p{Zl}\\p{Zp}]");

    private final Optional<String> head;
    private final String directoryName;
    private final String replaceKey;

    private CheckoutIdentity(Optional<String> head, String directoryName, String replaceKey) {
        this.head = head;
        this.directoryName = directoryName;
        this.replaceKey = replaceKey;
    }

    static CheckoutIdentity read(Path projectDirectory) {
        Path project = projectDirectory.toAbsolutePath().normalize();
        Path checkout = checkoutRoot(project).orElse(project);
        Path name = checkout.getFileName();
        return new CheckoutIdentity(
                head(checkout.resolve(".git")).flatMap(CheckoutIdentity::printable),
                name == null ? "" : printable(name.toString()).orElse(""),
                "mvn-ding-" + Integer.toHexString(project.toString().hashCode()));
    }

    /** The branch or commit, else the directory name; nothing when it would only repeat the project name. */
    Optional<String> label(String project) {
        return Optional.of(head.orElse(directoryName))
                .filter(label -> !label.isEmpty() && !label.equals(project));
    }

    /** The same for every build of one project directory, and different between checkouts. */
    String replaceKey() {
        return replaceKey;
    }

    private static Optional<Path> checkoutRoot(Path project) {
        for (Path directory = project; directory != null; directory = directory.getParent()) {
            if (Files.exists(directory.resolve(".git"))) {
                return Optional.of(directory);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> head(Path dotGit) {
        try {
            Optional<Path> gitDirectory = Files.isDirectory(dotGit)
                    ? Optional.of(dotGit)
                    : firstLine(dotGit)
                            .filter(line -> line.startsWith(GIT_DIRECTORY_POINTER))
                            .map(line -> dotGit.resolveSibling(line.substring(GIT_DIRECTORY_POINTER.length())));
            return gitDirectory.flatMap(directory -> firstLine(directory.resolve("HEAD")))
                    .flatMap(CheckoutIdentity::branchOrCommit);
        } catch (RuntimeException e) {
            LOGGER.debug("Unable to read the git checkout at {}", dotGit, e);
            return Optional.empty();
        }
    }

    private static Optional<String> branchOrCommit(String head) {
        if (head.startsWith(BRANCH_POINTER)) {
            return Optional.of(head.substring(BRANCH_POINTER.length()))
                    .filter(branch -> !branch.equals(REFTABLE_PLACEHOLDER));
        }
        return Optional.of(head)
                .filter(id -> COMMIT.matcher(id).matches())
                .map(id -> id.substring(0, SHORT_COMMIT_LENGTH));
    }

    private static Optional<String> firstLine(Path file) {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try (InputStream content = Files.newInputStream(file)) {
            return new String(content.readNBytes(MAX_READ_BYTES), StandardCharsets.UTF_8)
                    .lines()
                    .findFirst()
                    .map(String::strip);
        } catch (IOException e) {
            LOGGER.debug("Unable to read {}", file, e);
            return Optional.empty();
        }
    }

    private static Optional<String> printable(String text) {
        String clean = UNPRINTABLE.matcher(text).replaceAll("").strip();
        if (clean.isEmpty()) {
            return Optional.empty();
        }
        if (clean.codePointCount(0, clean.length()) <= MAX_LABEL_LENGTH) {
            return Optional.of(clean);
        }
        int end = clean.offsetByCodePoints(0, MAX_LABEL_LENGTH - SHORTENED.length());
        return Optional.of(clean.substring(0, end) + SHORTENED);
    }
}
