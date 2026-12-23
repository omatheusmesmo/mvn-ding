package dev.omatheusmesmo.mvn.ding;

import java.util.Optional;

/** A replace key marks notifications that supersede each other, where the desktop supports replacing them. */
public record Notification(NotificationKind kind, String title, String body, Optional<String> replaceKey) {

    public Notification(NotificationKind kind, String title, String body) {
        this(kind, title, body, Optional.empty());
    }
}
