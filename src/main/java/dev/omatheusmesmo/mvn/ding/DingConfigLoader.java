package dev.omatheusmesmo.mvn.ding;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.HashSet;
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
    private static final String AGENT_VARIABLE_PREFIX = "MVN_DING_AGENTS_";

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

    private final Properties projectFile;
    private final Properties userFile;
    private final Map<String, String> environment;
    private final Properties userProperties;

    private DingConfigLoader(
            Properties projectFile, Properties userFile, Map<String, String> environment, Properties userProperties) {
        this.projectFile = projectFile;
        this.userFile = userFile;
        this.environment = environment;
        this.userProperties = userProperties;
    }

    /**
     * Resolves each key on its own, from the first source that has a valid value: user properties, environment,
     * project file, user file, then the defaults. The running agent is needed to find its environment variable.
     */
    public static DingConfig load(
            Path projectFile,
            Path userFile,
            Map<String, String> environment,
            Properties userProperties,
            Optional<String> agent) {
        return new DingConfigLoader(read(projectFile), read(userFile), environment, userProperties).resolve(agent);
    }

    private DingConfig resolve(Optional<String> agent) {
        DingConfig defaults = DingConfig.defaults();
        return new DingConfig(
                setting(MODE, value -> parseEnum(DingMode.class, value)).orElse(defaults.mode()),
                setting(SOUND, DingConfigLoader::parseSwitch).orElse(defaults.sound()),
                setting(SLOW_BUILD, DingConfigLoader::parseThreshold),
                agentPolicies(agent),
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
                        projectFile.getProperty(setting.property()),
                        userFile.getProperty(setting.property()))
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

    private Map<String, AgentPolicy> agentPolicies(Optional<String> agent) {
        Map<String, AgentPolicy> policies = new HashMap<>();
        for (String name : agentNames(agent)) {
            setting(agentSetting(name), value -> parseEnum(AgentPolicy.class, value))
                    .ifPresent(policy -> policies.put(name, policy));
        }
        return policies;
    }

    private Set<String> agentNames(Optional<String> agent) {
        Set<String> names = new HashSet<>();
        agent.ifPresent(names::add);
        for (Properties source : List.of(userProperties, projectFile, userFile)) {
            for (String key : source.stringPropertyNames()) {
                if (key.startsWith(AGENT_PREFIX)) {
                    names.add(key.substring(AGENT_PREFIX.length()));
                }
            }
        }
        return names;
    }

    private static Setting agentSetting(String name) {
        String suffix = name.toUpperCase(Locale.ROOT).replace('-', '_').replace('.', '_');
        return new Setting(AGENT_PREFIX + name, AGENT_VARIABLE_PREFIX + suffix);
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
