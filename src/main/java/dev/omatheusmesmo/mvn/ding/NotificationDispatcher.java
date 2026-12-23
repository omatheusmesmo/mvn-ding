package dev.omatheusmesmo.mvn.ding;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class NotificationDispatcher {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationDispatcher.class);

    private final Duration deadline;

    public NotificationDispatcher(Duration deadline) {
        this.deadline = deadline;
    }

    /**
     * Delivers to every channel in turn on a daemon thread and waits at most until the deadline, which the channels
     * share. It never propagates a delivery failure, and a failing channel does not stop the ones after it.
     */
    public void dispatch(List<Notifier> channels, Notification notification) {
        Thread delivery = new Thread(
                () -> channels.forEach(channel -> deliver(channel, notification)), "mvn-ding");
        delivery.setDaemon(true);
        delivery.start();
        try {
            TimeUnit.NANOSECONDS.timedJoin(delivery, deadline.toNanos());
            if (delivery.isAlive()) {
                LOGGER.debug("Notification still pending after {}", deadline);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void deliver(Notifier notifier, Notification notification) {
        try {
            notifier.send(notification);
        } catch (Throwable e) {
            LOGGER.debug("Notification failed", e);
        }
    }
}
