package dev.omatheusmesmo.mvn.ding;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Decides from the environment alone where desktop delivery goes. A remote or automated session is skipped unless the
 * user forces delivery, which cannot help a Linux session with no desktop to reach.
 */
record DesktopRoute(Target target, String reason) {

    enum Target {
        LOCAL,
        WINDOWS_HOST,
        NONE
    }

    static DesktopRoute of(String operatingSystem, Map<String, String> environment, boolean forced) {
        Optional<String> remote = remoteSession(environment);
        if (remote.isPresent() && !forced) {
            return new DesktopRoute(Target.NONE, remote.get() + " (ding.mode=on notifies anyway)");
        }
        String overridden = remote.map(session -> ", " + session + " overridden by ding.mode=on")
                .orElse("");
        boolean linux = operatingSystem.toLowerCase(Locale.ROOT).startsWith("linux");
        if (linux && anySet(environment, "WSL_DISTRO_NAME", "WSL_INTEROP")) {
            return new DesktopRoute(Target.WINDOWS_HOST, "WSL, using the Windows toast" + overridden);
        }
        if (linux && !anySet(environment, "DISPLAY", "WAYLAND_DISPLAY", "DBUS_SESSION_BUS_ADDRESS")) {
            return new DesktopRoute(Target.NONE, "no DISPLAY, WAYLAND_DISPLAY or DBUS_SESSION_BUS_ADDRESS");
        }
        return new DesktopRoute(Target.LOCAL, "this host" + overridden);
    }

    private static Optional<String> remoteSession(Map<String, String> environment) {
        if (isTrue(environment, "CI")) {
            return Optional.of("CI=true");
        }
        if (anySet(environment, "SSH_CONNECTION", "SSH_TTY")) {
            return Optional.of("SSH session");
        }
        if (isTrue(environment, "CLAUDE_CODE_REMOTE")) {
            return Optional.of("Claude Code cloud session");
        }
        return Optional.empty();
    }

    private static boolean isTrue(Map<String, String> environment, String name) {
        return "true".equalsIgnoreCase(environment.get(name));
    }

    private static boolean anySet(Map<String, String> environment, String... names) {
        return Stream.of(names)
                .map(environment::get)
                .anyMatch(value -> value != null && !value.isBlank());
    }
}
