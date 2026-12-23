package dev.omatheusmesmo.mvn.ding;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DesktopNotifiers {

    private static final Logger LOGGER = LoggerFactory.getLogger(DesktopNotifiers.class);
    private static final String XDG_LIST_SEPARATOR = ":";
    private static final String DEFAULT_DATA_DIRECTORIES = "/usr/local/share:/usr/share";
    private static final Path MAC_SOUNDS = Path.of("/System/Library/Sounds");

    private DesktopNotifiers() {
    }

    /**
     * Selects the channels that apply to this system and session, which may be none. Forced delivery ignores the signs
     * of a remote or automated session.
     */
    public static List<Notifier> forOperatingSystem(
            String name,
            CommandRunner runner,
            boolean sound,
            Map<String, String> environment,
            String userHome,
            boolean forced) {
        DesktopRoute route = DesktopRoute.of(name, environment, forced);
        LOGGER.debug("mvn-ding: desktop delivery {}: {}", route.target(), route.reason());
        BundledAssets bundled = BundledAssets.in(environment, userHome);
        return switch (route.target()) {
            case NONE -> List.of();
            case WINDOWS_HOST -> List.of(WindowsNotifier.acrossWsl(runner, sound, bundled, environment.get("WSLENV")));
            case LOCAL -> local(name, runner, sound, environment, bundled);
        };
    }

    private static List<Notifier> local(
            String name, CommandRunner runner, boolean sound, Map<String, String> environment, BundledAssets bundled) {
        String system = name.toLowerCase(Locale.ROOT);
        if (system.startsWith("linux")) {
            return List.of(new LinuxNotifier(runner, sound, dataDirectories(environment), bundled));
        }
        if (system.startsWith("mac")) {
            return List.of(new MacNotifier(runner, sound, MAC_SOUNDS, bundled));
        }
        if (system.startsWith("windows")) {
            return List.of(new WindowsNotifier(runner, sound, bundled));
        }
        return List.of();
    }

    private static List<Path> dataDirectories(Map<String, String> environment) {
        String configured = environment.get("XDG_DATA_DIRS");
        String directories = configured == null || configured.isBlank() ? DEFAULT_DATA_DIRECTORIES : configured;
        return Stream.of(directories.split(XDG_LIST_SEPARATOR))
                .filter(directory -> !directory.isBlank())
                .map(Path::of)
                .toList();
    }
}
