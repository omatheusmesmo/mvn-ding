package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class DesktopNotifiersTest {

    @TempDir
    Path directory;

    private static final Notification SUCCESS = new Notification(NotificationKind.SUCCESS, "Build succeeded", "3 modules");
    private static final Notification FAILURE = new Notification(NotificationKind.FAILURE, "Build failed", "<core> & api");
    private static final Notification SLOW = new Notification(NotificationKind.SLOW, "Slow build", "3m 0s");

    @ParameterizedTest
    @CsvSource({"Linux, LinuxNotifier", "Mac OS X, MacNotifier", "Windows 11, WindowsNotifier"})
    void selectsTheNotifierForTheOperatingSystem(String system, String expected) {
        List<Notifier> channels = select(system, Map.of("DISPLAY", ":0"), new RecordingRunner(CommandResult.SUCCEEDED));

        assertEquals(
                List.of(expected),
                channels.stream().map(channel -> channel.getClass().getSimpleName()).toList());
    }

    @Test
    void unsupportedSystemHasNoNotifier() {
        assertTrue(select("FreeBSD", Map.of(), new RecordingRunner(CommandResult.SUCCEEDED)).isEmpty());
    }

    @Test
    void headlessLinuxHasNoNotifier() {
        assertTrue(select("Linux", Map.of(), new RecordingRunner(CommandResult.SUCCEEDED)).isEmpty());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ''          | MVN_DING_TITLE/w:MVN_DING_BODY/w:MVN_DING_SOUND/pw
            USERPROFILE | USERPROFILE:MVN_DING_TITLE/w:MVN_DING_BODY/w:MVN_DING_SOUND/pw
            """)
    void wslSendsTheWindowsToastAndSharesItsTextWithWindows(String alreadyShared, String expected) {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);
        Map<String, String> environment = Map.of(
                "WSL_DISTRO_NAME", "Ubuntu",
                "WSLENV", alreadyShared,
                "XDG_CACHE_HOME", directory.toString());

        select("Linux", environment, runner).forEach(channel -> channel.send(FAILURE));

        assertTrue(runner.ran.isEmpty());
        assertEquals("powershell.exe", runner.launched.get(0).get(0));
        assertEquals(expected, runner.environments.get(0).get(WindowsNotifier.WSL_SHARING_VARIABLE));
        assertEquals(FAILURE.body(), runner.environments.get(0).get(WindowsNotifier.BODY_VARIABLE));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void linuxPlaysADifferentSoundForEachResult() throws Exception {
        installSystemSounds();
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);
        LinuxNotifier notifier = linux(runner, true);

        notifier.send(SUCCESS);
        notifier.send(FAILURE);
        notifier.send(SLOW);

        fakePlayer("canberra-gtk-play", 0);
        assertEquals(
                List.of(
                        "canberra-gtk-play -i complete",
                        "canberra-gtk-play -i dialog-error",
                        "canberra-gtk-play -i dialog-warning"),
                playLaunched(runner));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void linuxSkipsMissingSoundPlayers() throws Exception {
        installSystemSounds();
        fakePlayer("paplay", 0);
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);

        linux(runner, true).send(SUCCESS);

        assertEquals(List.of("paplay " + systemSound("complete")), playLaunched(runner));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void linuxFallsThroughSoundPlayersThatStartAndFail() throws Exception {
        installSystemSounds();
        fakePlayer("canberra-gtk-play", 1);
        fakePlayer("pw-play", 1);
        fakePlayer("paplay", 0);
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);

        linux(runner, true).send(SUCCESS);

        assertEquals(
                List.of(
                        "canberra-gtk-play -i complete",
                        "pw-play " + systemSound("complete"),
                        "paplay " + systemSound("complete")),
                playLaunched(runner));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void linuxFallsThroughToAplayForTheBundledSound() throws Exception {
        fakePlayer("pw-play", 1);
        fakePlayer("paplay", 1);
        fakePlayer("aplay", 0);
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);

        linux(runner, true).send(SUCCESS);

        Path extracted = directory.resolve("cache/success.wav");
        assertEquals(
                List.of("pw-play " + extracted, "paplay " + extracted, "aplay -q " + extracted),
                playLaunched(runner));
    }

    @Test
    void linuxStillShowsThePopupWhenNoSoundCanBeStarted() {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED, "/bin/sh");

        linux(runner, true).send(SUCCESS);

        assertTrue(runner.launched.isEmpty());
        assertEquals("notify-send", runner.ran.get(0).get(0));
    }

    @Test
    void linuxDoesNotRepeatASoundTheDaemonMayAlreadyBePlaying() throws IOException {
        installSystemSounds();
        RecordingRunner runner = new RecordingRunner(CommandResult.TIMED_OUT);
        runner.capabilities = "(['sound'],)";

        linux(runner, true).send(SUCCESS);

        assertTrue(runner.launched.isEmpty());
    }

    @Test
    void linuxEscapesMarkupAndMarksFailuresCritical() {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);

        linux(runner, false).send(FAILURE);

        List<String> command = runner.ran.get(0);
        assertTrue(command.contains("--urgency=critical"));
        assertEquals("&lt;core&gt; &amp; api", Lists.last(command));
        assertTrue(runner.launched.isEmpty());
    }

    @ParameterizedTest
    @EnumSource(CommandResult.class)
    void deliveryResultNeverEscapesTheNotifier(CommandResult result) {
        assertDoesNotThrow(() -> linux(new RecordingRunner(result), true).send(FAILURE));
        assertDoesNotThrow(() -> mac(new RecordingRunner(result), true).send(FAILURE));
    }

    @Test
    void macPassesTextAsArgumentsAndAddsSoundOnlyWhenEnabled() {
        RecordingRunner loud = new RecordingRunner(CommandResult.SUCCEEDED);
        RecordingRunner quiet = new RecordingRunner(CommandResult.SUCCEEDED);

        mac(loud, true).send(FAILURE);
        mac(quiet, false).send(FAILURE);

        assertEquals("Basso", Lists.last(loud.ran.get(0)));
        assertEquals(FAILURE.body(), Lists.last(quiet.ran.get(0)));
        assertFalse(String.join(" ", quiet.ran.get(0)).contains("sound name"));
    }

    @Test
    void windowsKeepsTextOutOfTheScript() {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);

        windows(runner, true).send(FAILURE);

        String script = Lists.last(runner.launched.get(0));
        assertFalse(script.contains(FAILURE.body()));
        assertFalse(script.contains("\""));
        assertTrue(script.contains("Notification.Reminder"));
        assertFalse(runner.environments.get(0).containsKey(WindowsNotifier.WSL_SHARING_VARIABLE));
        assertEquals(FAILURE.body(), runner.environments.get(0).get(WindowsNotifier.BODY_VARIABLE));
    }

    @Test
    void windowsToastIsSilentWhenSoundIsDisabled() {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);

        windows(runner, false).send(SUCCESS);

        assertTrue(Lists.last(runner.launched.get(0)).contains("silent=''true''"));
    }

    @Test
    void windowsWithoutPowerShellIsANoOp() {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED, "powershell.exe");

        assertDoesNotThrow(() -> windows(runner, true).send(SUCCESS));
        assertTrue(runner.launched.isEmpty());
    }

    @Test
    void linuxLetsACapableDaemonPlayTheSound() throws IOException {
        installSystemSounds();
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);
        runner.capabilities = "(['body', 'sound'],)";

        linux(runner, true).send(FAILURE);

        assertTrue(runner.launched.isEmpty());
        assertTrue(runner.ran.get(0).contains("--hint=string:sound-name:dialog-error"));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void linuxPlaysItselfWhenTheCapableDaemonCannotShowTheNotification() throws Exception {
        installSystemSounds();
        RecordingRunner runner = new RecordingRunner(CommandResult.FAILED);
        runner.capabilities = "(['sound'],)";

        linux(runner, true).send(SUCCESS);

        fakePlayer("canberra-gtk-play", 0);
        assertEquals(List.of("canberra-gtk-play -i complete"), playLaunched(runner));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void linuxUsesTheBundledSoundOnlyWithoutSystemSounds() throws Exception {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);

        linux(runner, true).send(SUCCESS);

        Path extracted = directory.resolve("cache/success.wav");
        fakePlayer("pw-play", 0);
        assertEquals(List.of("pw-play " + extracted), playLaunched(runner));
        assertTrue(Files.size(extracted) > 1000);
    }

    @Test
    void linuxAsksTheDaemonToStayQuietWhenSoundIsDisabled() {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);
        runner.capabilities = "(['sound'],)";

        linux(runner, false).send(SUCCESS);

        assertTrue(runner.launched.isEmpty());
        assertTrue(runner.ran.get(0).contains("--hint=boolean:suppress-sound:true"));
    }

    @Test
    void macPlaysTheSystemSoundWhenTheNotificationCannotBeShown() throws IOException {
        Path glass = Files.createFile(Files.createDirectories(directory.resolve("mac")).resolve("Glass.aiff"));
        RecordingRunner runner = new RecordingRunner(CommandResult.FAILED);

        mac(runner, true).send(SUCCESS);
        mac(runner, true).send(FAILURE);

        assertEquals(
                List.of(
                        List.of("afplay", glass.toString()),
                        List.of("afplay", directory.resolve("cache/failure.wav").toString())),
                runner.launched);
    }

    @Test
    void windowsOffersTheBundledSoundAsTheLastResort() {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);

        windows(runner, true).send(SUCCESS);

        String script = Lists.last(runner.launched.get(0));
        assertTrue(script.indexOf("ms-winsoundevent") < script.indexOf("catch"));
        assertTrue(script.contains("Media\\Windows Notify System Generic.wav"));
        assertEquals(
                directory.resolve("cache/success.wav").toString(),
                runner.environments.get(0).get(WindowsNotifier.SOUND_VARIABLE));
    }

    @Test
    void linuxUsesTheIconsOfTheInstalledThemes() throws IOException {
        Path emblems = Files.createDirectories(directory.resolve("share/icons/theme/scalable/emblems"));
        Files.createFile(emblems.resolve("emblem-success.svg"));
        Path status = Files.createDirectories(directory.resolve("share/icons/other/status/48"));
        Files.createFile(status.resolve("dialog-error.svg"));
        Files.createFile(status.resolve("dialog-warning.svg"));
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);
        LinuxNotifier notifier = linux(runner, false);

        notifier.send(SUCCESS);
        notifier.send(FAILURE);
        notifier.send(SLOW);

        assertTrue(runner.ran.get(0).contains("--icon=emblem-success"));
        assertTrue(runner.ran.get(1).contains("--icon=dialog-error"));
        assertTrue(runner.ran.get(2).contains("--icon=dialog-warning"));
        assertTrue(runner.ran.get(2).contains("--urgency=normal"));
    }

    @Test
    void linuxUsesADifferentBundledIconForEachResultWithoutThemes() throws IOException {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);
        LinuxNotifier notifier = linux(runner, false);

        notifier.send(SUCCESS);
        notifier.send(FAILURE);
        notifier.send(SLOW);

        List<String> names = List.of("success.png", "failure.png", "slow.png");
        for (int index = 0; index < names.size(); index++) {
            Path icon = directory.resolve("cache").resolve(names.get(index));
            assertTrue(runner.ran.get(index).contains("--icon=" + icon), runner.ran.get(index).toString());
            assertTrue(Files.size(icon) > 500);
        }
    }

    @Test
    void macAndWindowsGiveSlowBuildsTheirOwnSound() {
        RecordingRunner mac = new RecordingRunner(CommandResult.SUCCEEDED);
        RecordingRunner windows = new RecordingRunner(CommandResult.SUCCEEDED);

        mac(mac, true).send(SLOW);
        windows(windows, true).send(SLOW);

        assertEquals("Funk", Lists.last(mac.ran.get(0)));
        String script = Lists.last(windows.launched.get(0));
        assertTrue(script.contains("Notification.IM"));
        assertTrue(script.contains("Windows Exclamation.wav"));
        assertTrue(script.contains("placement=''attribution''>mvn-ding<"));
        assertEquals(
                directory.resolve("cache/slow.wav").toString(),
                windows.environments.get(0).get(WindowsNotifier.SOUND_VARIABLE));
    }

    private List<Notifier> select(String system, Map<String, String> environment, CommandRunner runner) {
        return DesktopNotifiers.forOperatingSystem(system, runner, true, environment, "/home/user", false);
    }

    private void installSystemSounds() throws IOException {
        Path sounds = Files.createDirectories(directory.resolve("share/sounds/freedesktop/stereo"));
        Files.createFile(sounds.resolve("complete.oga"));
        Files.createFile(sounds.resolve("dialog-error.oga"));
        Files.createFile(sounds.resolve("dialog-warning.oga"));
    }

    private Path systemSound(String event) {
        return directory.resolve("share/sounds/freedesktop/stereo/" + event + ".oga");
    }

    private void fakePlayer(String name, int exitStatus) throws IOException {
        Path player = Files.createDirectories(directory.resolve("bin")).resolve(name);
        Files.writeString(player, "#!/bin/sh\necho \"" + name + " $*\" >> '" + directory.resolve("calls.log")
                + "'\nexit " + exitStatus + "\n");
        assertTrue(player.toFile().setExecutable(true));
    }

    private List<String> playLaunched(RecordingRunner runner) throws IOException, InterruptedException {
        for (List<String> command : runner.launched) {
            ProcessBuilder builder = new ProcessBuilder(command).inheritIO();
            builder.environment().put("PATH", directory.resolve("bin").toString());
            assertTrue(builder.start().waitFor(5, TimeUnit.SECONDS), command.toString());
        }
        return Files.readAllLines(directory.resolve("calls.log"));
    }

    @Test
    void linuxAsksTheDaemonToReplaceThePreviousNotificationOfTheSameCheckout() {
        RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);
        Notification keyed =
                new Notification(NotificationKind.SUCCESS, "shop (main)", "1.0s", Optional.of("mvn-ding-1a2b"));

        linux(runner, false).send(keyed);
        linux(runner, false).send(SUCCESS);

        List<String> replacing = runner.ran.get(0);
        int hint = replacing.indexOf("--hint=string:x-canonical-private-synchronous:mvn-ding-1a2b");
        assertTrue(hint > 0 && hint < replacing.indexOf("--"), replacing.toString());
        assertTrue(replacing.contains("--hint=boolean:suppress-sound:true"), replacing.toString());
        assertEquals(List.of("--", "shop (main)", "1.0s"), replacing.subList(replacing.size() - 3, replacing.size()));
        assertTrue(runner.ran.get(1).stream().noneMatch(argument -> argument.contains("synchronous")));
    }

    private LinuxNotifier linux(CommandRunner runner, boolean sound) {
        return new LinuxNotifier(runner, sound, List.of(directory.resolve("share")), bundled());
    }

    private MacNotifier mac(CommandRunner runner, boolean sound) {
        return new MacNotifier(runner, sound, directory.resolve("mac"), bundled());
    }

    private WindowsNotifier windows(CommandRunner runner, boolean sound) {
        return new WindowsNotifier(runner, sound, bundled());
    }

    private BundledAssets bundled() {
        return new BundledAssets(directory.resolve("cache"));
    }
}
