package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Hands the generated commands to the real interpreters. A headless machine may be unable to show a notification, so
 * what is asserted is that the script is accepted, not that anything appears.
 */
class NotifierInterpreterTest {

    private static final String TITLE = "shop \"quoted\" 'single' \\ $(id)";
    private static final String BODY = "<core> & api: failed\nafter 1.0s";
    private static final Pattern APPLESCRIPT_REJECTION =
            Pattern.compile("syntax error|\\((-1700|-1728|-2740|-2741|-2753)\\)");
    private static final String PARSE_POWERSHELL = """
            $tokens = $null; $errors = $null;
            [System.Management.Automation.Language.Parser]::ParseInput($env:MVN_DING_SCRIPT, [ref]$tokens, [ref]$errors) | Out-Null;
            if ($errors.Count) { $errors | ForEach-Object { $_.Message }; exit 1 }
            """;
    private static final String SHOW = "[Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier";
    private static final String CATCH = "} catch {\n";
    private static final int TOAST_REFUSED = 3;

    @TempDir
    Path directory;

    @ParameterizedTest
    @EnumSource(NotificationKind.class)
    @EnabledOnOs(OS.MAC)
    void osascriptAcceptsTheGeneratedCommand(NotificationKind kind) throws Exception {
        for (boolean sound : new boolean[] {true, false}) {
            RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);
            new MacNotifier(runner, sound, directory, bundled()).send(new Notification(kind, TITLE, BODY));
            List<String> command = runner.ran.get(0);

            Result compiled = execute(compilation(command), Map.of());
            Result delivered = execute(command, Map.of());

            assertEquals(0, compiled.exitCode(), compiled.output());
            assertTrue(
                    delivered.exitCode() == 0 || !APPLESCRIPT_REJECTION.matcher(delivered.output()).find(),
                    delivered.output());
            System.out.println("osascript exit " + delivered.exitCode() + " " + delivered.output());
        }
    }

    @ParameterizedTest
    @EnumSource(NotificationKind.class)
    @EnabledOnOs(OS.MAC)
    void osacompileRejectsABrokenScript(NotificationKind kind) throws Exception {
        Result compiled = execute(compilation(List.of("osascript", "-e", "display notification (" + kind)), Map.of());

        assertNotEquals(0, compiled.exitCode(), compiled.output());
    }

    @ParameterizedTest
    @EnumSource(NotificationKind.class)
    @EnabledOnOs(OS.WINDOWS)
    void powerShellAcceptsTheGeneratedScript(NotificationKind kind) throws Exception {
        for (boolean sound : new boolean[] {true, false}) {
            RecordingRunner runner = new RecordingRunner(CommandResult.SUCCEEDED);
            new WindowsNotifier(runner, sound, bundled()).send(new Notification(kind, TITLE, BODY));
            List<String> command = runner.launched.get(0);
            Map<String, String> variables = runner.environments.get(0);
            String script = Lists.last(command);
            assertTrue(script.contains(SHOW) && script.contains(CATCH), script);
            String reporting = script.replace(CATCH, CATCH + "Write-Output $_.Exception.ToString(); exit 3\n");
            String withoutShow = reporting.replaceAll("(?m)^" + Pattern.quote(SHOW) + ".*$", "Write-Output \\$xml.GetXml();");

            Result parsed = execute(powerShell(command, PARSE_POWERSHELL), Map.of("MVN_DING_SCRIPT", script));
            Result built = execute(powerShell(command, withoutShow), variables);
            Result shown = execute(powerShell(command, reporting), variables);
            Result delivered = execute(command, variables);

            assertEquals(0, parsed.exitCode(), parsed.output());
            assertEquals(0, built.exitCode(), built.output());
            assertTrue(built.output().contains("&lt;core&gt; &amp; api"), built.output());
            assertTrue(shown.exitCode() == 0 || shown.exitCode() == TOAST_REFUSED, shown.output());
            System.out.println("toast exit " + shown.exitCode() + " " + shown.output());
            if (sound) {
                assertFallbackSoundLoads(command, script, variables);
            } else {
                assertEquals(0, delivered.exitCode(), delivered.output());
            }
        }
    }

    @ParameterizedTest
    @EnumSource(NotificationKind.class)
    @EnabledOnOs(OS.WINDOWS)
    void powerShellParserRejectsABrokenScript(NotificationKind kind) throws Exception {
        Result parsed = execute(
                powerShell(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ""), PARSE_POWERSHELL),
                Map.of("MVN_DING_SCRIPT", "try { '" + kind));

        assertNotEquals(0, parsed.exitCode(), parsed.output());
    }

    private void assertFallbackSoundLoads(List<String> command, String script, Map<String, String> variables)
            throws IOException, InterruptedException {
        String fallback = script.substring(script.indexOf(CATCH) + CATCH.length(), script.lastIndexOf('}'));
        assertTrue(fallback.contains(".PlaySync()"), script);

        Result loaded = execute(
                powerShell(command, "$ErrorActionPreference = 'Stop';\n" + fallback.replace(".PlaySync()", ".Load()")),
                variables);

        assertEquals(0, loaded.exitCode(), loaded.output());
    }

    private static List<String> powerShell(List<String> generated, String script) {
        List<String> command = new ArrayList<>(generated.subList(0, generated.size() - 1));
        command.add(script);
        return command;
    }

    private List<String> compilation(List<String> osascript) {
        List<String> command = new ArrayList<>(List.of("osacompile", "-o", directory.resolve("check.scpt").toString()));
        for (int index = 1; index < osascript.size() - 1; index++) {
            if (osascript.get(index).equals("-e")) {
                command.add("-e");
                command.add(osascript.get(index + 1));
            }
        }
        return command;
    }

    private BundledAssets bundled() {
        return new BundledAssets(directory.resolve("cache"));
    }

    private Result execute(List<String> command, Map<String, String> variables)
            throws IOException, InterruptedException {
        Path log = Files.createTempFile(directory, "interpreter", ".log");
        ProcessBuilder builder = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(log.toFile());
        builder.environment().putAll(variables);
        Process process = builder.start();
        process.getOutputStream().close();
        if (!process.waitFor(90, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Interpreter timed out: " + command);
        }
        return new Result(process.exitValue(), new String(Files.readAllBytes(log)));
    }

    private record Result(int exitCode, String output) {
    }
}
