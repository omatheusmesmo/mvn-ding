package dev.omatheusmesmo.mvn.ding;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

class NotificationDispatcherTest {

    private static final Notification NOTIFICATION = new Notification(NotificationKind.SUCCESS, "title", "body");

    @Test
    void deliversOnADaemonThread() {
        AtomicBoolean daemon = new AtomicBoolean();
        AtomicReference<Notification> delivered = new AtomicReference<>();

        new NotificationDispatcher(Duration.ofSeconds(5)).dispatch(
                List.of(notification -> {
                    daemon.set(Thread.currentThread().isDaemon());
                    delivered.set(notification);
                }),
                NOTIFICATION);

        assertTrue(daemon.get());
        assertEquals(NOTIFICATION, delivered.get());
    }

    @Test
    void failingNotifierNeverReachesTheCaller() {
        NotificationDispatcher dispatcher = new NotificationDispatcher(Duration.ofSeconds(5));

        assertDoesNotThrow(() -> dispatcher.dispatch(
                List.of(notification -> {
                    throw new IllegalStateException("broken");
                }),
                NOTIFICATION));
    }

    @Test
    void everyChannelReceivesTheNotificationEvenAfterAFailingOne() {
        AtomicReference<Notification> delivered = new AtomicReference<>();

        new NotificationDispatcher(Duration.ofSeconds(5)).dispatch(
                List.of(
                        notification -> {
                            throw new IllegalStateException("broken");
                        },
                        delivered::set),
                NOTIFICATION);

        assertEquals(NOTIFICATION, delivered.get());
    }

    @Test
    void hangingNotifierIsAbandonedAtTheDeadline() {
        CountDownLatch release = new CountDownLatch(1);
        try {
            assertTimeoutPreemptively(
                    Duration.ofSeconds(5),
                    () -> new NotificationDispatcher(Duration.ofMillis(50)).dispatch(
                            List.of(notification -> {
                                try {
                                    release.await();
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                }
                            }),
                            NOTIFICATION));
        } finally {
            release.countDown();
        }
    }
}
