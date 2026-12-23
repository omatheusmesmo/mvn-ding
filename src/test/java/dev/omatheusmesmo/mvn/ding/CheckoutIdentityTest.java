package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CheckoutIdentityTest {

    @TempDir
    Path directory;

    @ParameterizedTest
    @ValueSource(strings = {"feat/login", "main", "master"})
    void namesTheBranchOfANormalCheckout(String branch) throws IOException {
        Path project = write("shop/.git/HEAD", "ref: refs/heads/" + branch + "\n").getParent().getParent();

        assertEquals(Optional.of(branch), label(project));
    }

    @Test
    void followsTheGitFileOfALinkedWorktreeFromASubdirectory() throws IOException {
        write("repository/.git/worktrees/fix/HEAD", "ref: refs/heads/fix/npe\n");
        write("absolute/.git", "gitdir: " + directory.resolve("repository/.git/worktrees/fix") + "\n");
        write("relative/.git", "gitdir: ../repository/.git/worktrees/fix\n");

        assertEquals(Optional.of("fix/npe"), label(directory.resolve("absolute")));
        assertEquals(Optional.of("fix/npe"), label(Files.createDirectories(directory.resolve("relative/backend"))));
    }

    @Test
    void aDetachedHeadShowsAShortCommitId() throws IOException {
        write("shop/.git/HEAD", "4b2375e0c1d2e3f4a5b6c7d8e9f0a1b2c3d4e5f6\n");

        assertEquals(Optional.of("4b2375e"), label(directory.resolve("shop")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "nonsense", "ref: refs/remotes/origin/main", "ref: refs/heads/.invalid"})
    void anUnusableHeadLeavesTheCheckoutDirectoryName(String head) throws IOException {
        write("shop-hotfix/.git/HEAD", head);

        assertEquals(Optional.of("shop-hotfix"), label(directory.resolve("shop-hotfix")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not a pointer", "gitdir: ../nowhere", "gitdir: \u0000"})
    void aBrokenGitFileLeavesTheCheckoutDirectoryName(String content) throws IOException {
        write("shop-hotfix/.git", content);

        assertEquals(Optional.of("shop-hotfix"), label(directory.resolve("shop-hotfix")));
    }

    @Test
    void aHeadThatIsNotAFileIsNotRead() throws IOException {
        Files.createDirectories(directory.resolve("shop-hotfix/.git/HEAD"));

        assertEquals(Optional.of("shop-hotfix"), label(directory.resolve("shop-hotfix")));
    }

    @Test
    void outsideGitTheDirectoryIsNamedOnlyWhenItDiffersFromTheProject() throws IOException {
        Path same = Files.createDirectories(directory.resolve("shop"));
        Path other = Files.createDirectories(directory.resolve("shop-copy"));

        assertEquals(Optional.empty(), label(same));
        assertEquals(Optional.of("shop-copy"), label(other));
    }

    @Test
    void hostileBranchNamesAreCleanedAndCapped() throws IOException {
        write("escape/.git/HEAD", "ref: refs/heads/\u001B[31mred\u0007\u202Eevil\u2028x\nsecond line");
        write("endless/.git/HEAD", "ref: refs/heads/" + "a".repeat(100_000));

        assertEquals(Optional.of("[31mredevilx"), label(directory.resolve("escape")));
        assertEquals(
                Optional.of("a".repeat(CheckoutIdentity.MAX_LABEL_LENGTH - 3) + "..."),
                label(directory.resolve("endless")));
    }

    @Test
    void theReplaceKeyIsStablePerCheckoutAndDiffersBetweenThem() throws IOException {
        Path first = Files.createDirectories(directory.resolve("first"));
        Path second = Files.createDirectories(directory.resolve("second"));

        String key = CheckoutIdentity.read(first).replaceKey();

        assertEquals(key, CheckoutIdentity.read(first.resolve("../first")).replaceKey());
        assertNotEquals(key, CheckoutIdentity.read(second).replaceKey());
        assertTrue(key.matches("mvn-ding-[0-9a-f]+"), key);
    }

    private static Optional<String> label(Path project) {
        return CheckoutIdentity.read(project).label("shop");
    }

    private Path write(String relative, String content) throws IOException {
        Path file = directory.resolve(relative);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }
}
