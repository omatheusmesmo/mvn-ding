package dev.omatheusmesmo.mvn.ding;

import static dev.omatheusmesmo.mvn.ding.DesktopRoute.Target.LOCAL;
import static dev.omatheusmesmo.mvn.ding.DesktopRoute.Target.NONE;
import static dev.omatheusmesmo.mvn.ding.DesktopRoute.Target.WINDOWS_HOST;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DesktopRouteTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Linux      | DISPLAY=:0                                   | LOCAL
            Linux      | WAYLAND_DISPLAY=wayland-1                    | LOCAL
            Linux      | DBUS_SESSION_BUS_ADDRESS=unix:path=/run/bus  | LOCAL
            Linux      | DISPLAY=:0;SSH_AUTH_SOCK=/tmp/agent          | LOCAL
            Linux      | DISPLAY=:0;CI=false;CLAUDE_CODE_REMOTE=false | LOCAL
            Linux      | ''                                           | NONE
            Linux      | DISPLAY=                                     | NONE
            Linux      | DISPLAY=:0;CI=true                           | NONE
            Linux      | DISPLAY=:0;CI=TRUE                           | NONE
            Linux      | DISPLAY=:0;SSH_CONNECTION=10.0.0.1 1 2 22    | NONE
            Linux      | DISPLAY=:0;SSH_TTY=/dev/pts/1                | NONE
            Linux      | DISPLAY=:0;CLAUDE_CODE_REMOTE=true           | NONE
            Linux      | WSL_DISTRO_NAME=Ubuntu                       | WINDOWS_HOST
            Linux      | WSL_INTEROP=/run/WSL/1_interop;DISPLAY=:0    | WINDOWS_HOST
            Linux      | WSL_DISTRO_NAME=Ubuntu;CI=true               | NONE
            Linux      | WSL_DISTRO_NAME=Ubuntu;SSH_TTY=/dev/pts/1    | NONE
            Mac OS X   | ''                                           | LOCAL
            Mac OS X   | SSH_CONNECTION=10.0.0.1 1 2 22               | NONE
            Windows 11 | ''                                           | LOCAL
            Windows 11 | CI=true                                      | NONE
            """)
    void routesByTheSession(String system, String variables, DesktopRoute.Target expected) {
        assertEquals(expected, DesktopRoute.of(system, environment(variables), false).target());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Linux    | DISPLAY=:0;CI=true                    | LOCAL
            Linux    | DISPLAY=:0;SSH_TTY=/dev/pts/1         | LOCAL
            Linux    | DISPLAY=:0;CLAUDE_CODE_REMOTE=true    | LOCAL
            Linux    | WSL_DISTRO_NAME=Ubuntu;CI=true        | WINDOWS_HOST
            Mac OS X | SSH_CONNECTION=10.0.0.1 1 2 22        | LOCAL
            Linux    | ''                                    | NONE
            Linux    | SSH_TTY=/dev/pts/1                    | NONE
            Linux    | CI=true                               | NONE
            """)
    void forcedModeOverridesTheSessionButNotAMissingDesktop(
            String system, String variables, DesktopRoute.Target expected) {
        assertEquals(expected, DesktopRoute.of(system, environment(variables), true).target());
    }

    private static Map<String, String> environment(String variables) {
        Map<String, String> environment = new HashMap<>();
        for (String variable : variables.split(";")) {
            if (!variable.isEmpty()) {
                String[] pair = variable.split("=", 2);
                environment.put(pair[0], pair[1]);
            }
        }
        return environment;
    }
}
