package dev.omatheusmesmo.mvn.ding;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A message pack: a properties file with numbered variants per outcome and, optionally, per situation. Keys read
 * {@code <outcome>[.<situation>].<number>} for a headline and end in {@code .note} for its flavour line;
 * {@code emoji=off} drops the outcome symbol. Packs ship under {@code personalities/}, or are a file the user names.
 * Other properties have no effect and are reported at DEBUG.
 */
record Personality(String name, Map<String, List<Line>> lines) {

    static final String CLASSIC = "classic";
    static final int MAX_PACK_BYTES = 16 * 1024;
    static final Pattern KEY = Pattern.compile(
            "((?:success|failure|slow)(?:\\.(?:recovered|faster|slower|long|late))?)\\.(\\d{1,3})(\\.note)?");

    private static final String EMOJI = "emoji";
    private static final Logger LOGGER = LoggerFactory.getLogger(Personality.class);
    private static final Pattern BUNDLED_NAME = Pattern.compile("[a-z0-9-]{1,40}");

    /** What a pack says about one build. */
    record Line(String headline, Optional<String> note, boolean emoji) {
    }

    Personality {
        lines = Map.copyOf(lines);
    }

    /**
     * The shipped pack of that name, else the pack file at that path, relative to the project root. Anything missing or
     * unusable gives {@code classic}.
     */
    static Personality load(String setting, Path root) {
        return bundled(setting)
                .or(() -> file(setting, root))
                .or(() -> {
                    LOGGER.debug("Unknown or unusable personality '{}', using {}", setting, CLASSIC);
                    return bundled(CLASSIC);
                })
                .orElseGet(() -> new Personality(CLASSIC, Map.of()));
    }

    private static Optional<Personality> bundled(String name) {
        if (!BUNDLED_NAME.matcher(name).matches()) {
            return Optional.empty();
        }
        try (InputStream resource = Personality.class.getResourceAsStream("/personalities/" + name + ".properties")) {
            return resource == null ? Optional.empty() : parse(name, resource.readAllBytes());
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Unable to read the personality {}", name, e);
            return Optional.empty();
        }
    }

    private static Optional<Personality> file(String setting, Path root) {
        try {
            Path file = root.resolve(setting);
            if (!Files.isRegularFile(file)) {
                return Optional.empty();
            }
            try (InputStream content = Files.newInputStream(file)) {
                byte[] bytes = content.readNBytes(MAX_PACK_BYTES + 1);
                return bytes.length > MAX_PACK_BYTES
                        ? Optional.empty()
                        : parse(file.toAbsolutePath().normalize().toString(), bytes);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Unable to read the personality file {}", setting, e);
            return Optional.empty();
        }
    }

    /** The properties with no effect: unknown keys, notes without a headline and unusable emoji values. */
    static List<String> ignored(Properties properties) {
        return properties.stringPropertyNames().stream()
                .filter(key -> !recognised(key, properties))
                .sorted()
                .toList();
    }

    private static boolean recognised(String key, Properties properties) {
        if (key.equals(EMOJI)) {
            String value = properties.getProperty(key).trim();
            return value.equalsIgnoreCase("on") || value.equalsIgnoreCase("off");
        }
        Matcher fields = KEY.matcher(key);
        return fields.matches()
                && (fields.group(3) == null
                        || properties.containsKey(key.substring(0, key.length() - fields.group(3).length())));
    }

    private static Optional<Personality> parse(String name, byte[] content) throws IOException {
        Properties properties = new Properties();
        properties.load(new StringReader(new String(content, StandardCharsets.UTF_8)));
        List<String> ignored = ignored(properties);
        if (!ignored.isEmpty()) {
            LOGGER.debug("Ignoring properties of the personality {}: {}", name, ignored);
        }
        boolean emoji = !"off".equalsIgnoreCase(properties.getProperty(EMOJI, "").trim());
        Map<String, Map<Integer, Line>> numbered = new HashMap<>();
        for (String key : properties.stringPropertyNames()) {
            Matcher fields = KEY.matcher(key);
            if (fields.matches() && fields.group(3) == null) {
                Optional<String> headline = FailureCause.sanitise(properties.getProperty(key));
                Optional<String> note = FailureCause.sanitise(properties.getProperty(key + ".note"));
                headline.ifPresent(text -> numbered.computeIfAbsent(fields.group(1), situation -> new TreeMap<>())
                        .put(Integer.parseInt(fields.group(2)), new Line(text, note, emoji)));
            }
        }
        Map<String, List<Line>> lines = new HashMap<>();
        numbered.forEach((situation, variants) -> lines.put(situation, new ArrayList<>(variants.values())));
        return Optional.of(new Personality(name, lines)).filter(pack -> !pack.lines().isEmpty());
    }
}
