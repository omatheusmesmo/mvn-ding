package dev.omatheusmesmo.mvn.ding;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Sounds and icons shipped with the extension, for systems without their own. Tools need files, so they are cached. */
public final class BundledAssets {

    private static final Logger LOGGER = LoggerFactory.getLogger(BundledAssets.class);
    private static final String APPLICATION = "mvn-ding";

    private final Path directory;

    public BundledAssets(Path directory) {
        this.directory = directory;
    }

    public static BundledAssets in(Map<String, String> environment, String userHome) {
        return new BundledAssets(cacheDirectory(environment, userHome));
    }

    static Path cacheDirectory(Map<String, String> environment, String userHome) {
        String cache = environment.get("XDG_CACHE_HOME");
        Path base = cache == null || cache.isBlank() ? Path.of(userHome, ".cache") : Path.of(cache);
        return base.resolve(APPLICATION);
    }

    public Optional<Path> sound(NotificationKind kind) {
        return extract("sounds", name(kind) + ".wav");
    }

    public Optional<Path> icon(NotificationKind kind) {
        return extract("icons", name(kind) + ".png");
    }

    private static String name(NotificationKind kind) {
        return kind.name().toLowerCase(Locale.ROOT);
    }

    private Optional<Path> extract(String folder, String name) {
        try (InputStream resource = BundledAssets.class.getResourceAsStream("/" + folder + "/" + name)) {
            if (resource == null) {
                return Optional.empty();
            }
            byte[] content = resource.readAllBytes();
            Path target = directory.resolve(name);
            if (!Files.isRegularFile(target) || Files.size(target) != content.length) {
                write(target, content);
            }
            return Optional.of(target);
        } catch (IOException e) {
            LOGGER.debug("Unable to extract the bundled file {}", name, e);
            return Optional.empty();
        }
    }

    private void write(Path target, byte[] content) throws IOException {
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "asset", ".tmp");
        try {
            Files.write(temporary, content);
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
