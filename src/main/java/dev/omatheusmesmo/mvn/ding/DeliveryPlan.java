package dev.omatheusmesmo.mvn.ding;

import java.time.Duration;
import java.util.Optional;

/** The desktop notification is only delivered for builds that ran at least {@code desktopAfter}. */
public record DeliveryPlan(boolean desktop, boolean terminal, boolean sound, Duration desktopAfter) {

    public DeliveryPlan(boolean desktop, boolean terminal, boolean sound) {
        this(desktop, terminal, sound, Duration.ZERO);
    }

    private static final DeliveryPlan SILENT = new DeliveryPlan(false, false, false);

    public static DeliveryPlan of(DingConfig config, Optional<String> agent) {
        return switch (config.mode()) {
            case OFF -> SILENT;
            case ON -> withDesktop(config);
            case AUTO -> agent.map(config::policyFor)
                    .map(policy -> switch (policy) {
                        case ON -> withDesktop(config);
                        case OFF -> SILENT;
                        case DESKTOP_OFF -> new DeliveryPlan(false, true, false);
                        case LONG_BUILDS -> new DeliveryPlan(true, true, config.sound(), config.longBuildThreshold());
                    })
                    .orElseGet(() -> withDesktop(config));
        };
    }

    public boolean silent() {
        return !desktop && !terminal;
    }

    public boolean desktopFor(Duration buildDuration) {
        return desktop && buildDuration.compareTo(desktopAfter) >= 0;
    }

    private static DeliveryPlan withDesktop(DingConfig config) {
        return new DeliveryPlan(true, true, config.sound());
    }
}
