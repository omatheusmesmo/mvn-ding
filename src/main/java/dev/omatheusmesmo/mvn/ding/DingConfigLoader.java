package dev.omatheusmesmo.mvn.ding;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DingConfigLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(DingConfigLoader.class);
    private static final String AGENT_PREFIX = "ding.agents.";

    private static final Setting MODE = new Setting("ding.mode", "MVN_DING_MODE");
    private static final Setting SOUND = new Setting("ding.sound", "MVN_DING_SOUND");
    private static final Setting SLOW_BUILD =
            new Setting("ding.slow-build-threshold", "MVN_DING_SLOW_BUILD_THRESHOLD");
    private static final Setting DETAIL = new Setting("ding.detail", "MVN_DING_DETAIL");
    private static final Setting HISTORY = new Setting("ding.history", "MVN_DING_HISTORY");
    private static final Setting AGENTS = new Setting("ding.agents", "MVN_DING_AGENTS");
    private static final Setting PERSONALITY = new Setting("ding.personality", "MVN_DING_PERSONALITY");
    private static final Setting LONG_BUILD =
            new Setting("ding.long-build-threshold", "MVN_DING_LONG_BUILD_THRESHOLD");
    private static final Setting COMMAND = new Setting("ding.command", "MVN_DING_COMMAND");
    private static final Setting COMMAND_ON = new Setting("ding.command.on", "MVN_DING_COMMAND_ON");
    private static final Setting COMMAND_AFTER = new Setting("ding.command.after", "MVN_DING_COMMAND_AFTER");

    private final Properties file;
    private final Map<String, String> environment;
    private final Properties userProperties;

    private DingConfigLoader(Properties file, Map<String, String> environment, Properties userProperties) {
        this.file = file;
        this.environment = environment;
        this.userProperties = userProperties;
    }

    public static DingConfig load(Path file, Map<String, String> environment, Properties userProperties) {
        return new DingConfigLoader(read(file), environment, userProperties).resolve();
    }

    private DingConfig resolve() {
        DingConfig defaults = DingConfig.defaults();
        return new DingConfig(
                setting(MODE, value -> parseEnum(DingMode.class, value)).orElse(defaults.mode()),
                setting(SOUND, DingConfigLoader::parseSwitch).orElse(defaults.sound()),
                setting(SLOW_BUILD, DingConfigLoader::parseThreshold),
                agentPolicies(),
                setting(DETAIL, value -> parseEnum(DingDetail.class, value)).orElse(defaults.detail()),
                setting(HISTORY, DingConfigLoader::parseSwitch).orElse(defaults.history()),
                setting(AGENTS, value -> parseEnum(AgentPolicy.class, value)).orElse(defaults.defaultAgentPolicy()),
                setting(PERSONALITY, Optional::of).orElse(defaults.personality()),
                setting(LONG_BUILD, DingConfigLoader::parseThreshold).orElse(defaults.longBuildThreshold()),
                commandHook(defaults.commandHook()));
    }

    private <T> Optional<T> setting(Setting setting, Function<String, Optional<T>> parser) {
        return Stream.of(
                        userProperties.getProperty(setting.property()),
                        environment.get(setting.variable()),
                        file.getProperty(setting.property()))
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> parse(setting.property(), value, parser))
                .flatMap(Optional::stream)
                .findFirst();
    }

    private CommandHookNotifier.Settings commandHook(CommandHookNotifier.Settings defaults) {
        return new CommandHookNotifier.Settings(
                setting(COMMAND, Optional::of),
                setting(COMMAND_ON, DingConfigLoader::parseKinds).orElse(defaults.on()),
                setting(COMMAND_AFTER, DingConfigLoader::parseThreshold));
    }

    private static Optional<Set<NotificationKind>> parseKinds(String value) {
        List<Optional<NotificationKind>> kinds = Stream.of(value.split(","))
                .map(name -> parseEnum(NotificationKind.class, name.trim()))
                .toList();
        if (kinds.isEmpty() || kinds.contains(Optional.<NotificationKind>empty())) {
            return Optional.empty();
        }
        return Optional.of(kinds.stream().flatMap(Optional::stream).collect(Collectors.toSet()));
    }

    private Map<String, AgentPolicy> agentPolicies() {
        Map<String, AgentPolicy> policies = new HashMap<>();
        for (String key : file.stringPropertyNames()) {
            if (key.startsWith(AGENT_PREFIX)) {
                parse(key, file.getProperty(key).trim(), value -> parseEnum(AgentPolicy.class, value))
                        .ifPresent(policy -> policies.put(key.substring(AGENT_PREFIX.length()), policy));
            }
        }
        return policies;
    }

    private static <T> Optional<T> parse(String key, String value, Function<String, Optional<T>> parser) {
        Optional<T> parsed = parser.apply(value);
        if (parsed.isEmpty()) {
            LOGGER.debug("Ignoring invalid value '{}' for {}", value, key);
        }
        return parsed;
    }

    private static <E extends Enum<E>> Optional<E> parseEnum(Class<E> type, String value) {
        String name = value.toUpperCase(Locale.ROOT).replace('-', '_');
        return Stream.of(type.getEnumConstants())
                .filter(constant -> constant.name().equals(name))
                .findFirst();
    }

    private static Optional<Boolean> parseSwitch(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "on" -> Optional.of(true);
            case "off" -> Optional.of(false);
            default -> Optional.empty();
        };
    }

    private static Optional<Duration> parseThreshold(String value) {
        try {
            return Optional.of(Duration.parse(value)).filter(duration -> !duration.isZero() && !duration.isNegative());
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static Properties read(Path path) {
        Properties properties = new Properties();
        if (!Files.isRegularFile(path)) {
            return properties;
        }
        try (Reader reader = Files.newBufferedReader(path)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.debug("Ignoring unreadable configuration file {}", path, e);
            return new Properties();
        }
        return properties;
    }

    private record Setting(String property, String variable) {
    }
}
