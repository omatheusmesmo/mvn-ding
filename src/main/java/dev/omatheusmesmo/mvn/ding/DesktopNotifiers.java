package dev.omatheusmesmo.mvn.ding;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

public final class DesktopNotifiers {

    private static final String DEFAULT_DATA_DIRECTORIES = "/usr/local/share:/usr/share";
    private static final Path MAC_SOUNDS = Path.of("/System/Library/Sounds");

    private DesktopNotifiers() {
    }

    /** Selects the channels that apply to this system, which may be none. */
    public static List<Notifier> forOperatingSystem(
            String name, CommandRunner runner, boolean sound, Map<String, String> environment, String userHome) {
        String system = name.toLowerCase(Locale.ROOT);
        BundledAssets bundled = BundledAssets.in(environment, userHome);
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
        return Stream.of(directories.split(File.pathSeparator))
                .filter(directory -> !directory.isBlank())
                .map(Path::of)
                .toList();
    }
}
