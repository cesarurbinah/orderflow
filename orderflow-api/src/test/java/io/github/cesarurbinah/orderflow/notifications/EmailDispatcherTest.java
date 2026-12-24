package io.github.cesarurbinah.orderflow.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import io.github.cesarurbinah.orderflow.orders.OrderEvent;
import io.github.cesarurbinah.orderflow.security.UserDirectory;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class EmailDispatcherTest {

    private static final Instant NOW = Instant.parse("2026-01-15T10:00:00Z");

    private final NotificationStore store = mock(NotificationStore.class);
    private final UserDirectory users = mock(UserDirectory.class);
    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final EmailDispatcher dispatcher = new EmailDispatcher(store, users, mailSender,
            new NotificationProperties("no-reply@test.local", 3, Duration.ofMinutes(1)),
            Clock.fixed(NOW, ZoneOffset.UTC), registry);

    @Test
    void nothingIsSentWhenEmailsAreDisabled() {
        pending(1);
        when(store.isEmailEnabled()).thenReturn(false);

        dispatcher.dispatch();

        verify(store).markSkipped(7L);
        verify(mailSender, never()).send(ArgumentMatchers.<SimpleMailMessage>any());
    }

    @Test
    void aFailedDeliveryIsRetriedWithAGrowingDelay() {
        pending(2);
        enabledAndFailing();

        dispatcher.dispatch();

        verify(store).retryAt(7L, NOW.plus(Duration.ofMinutes(2)));
        verify(store, never()).markSent(anyLong());
    }

    @Test
    void theLastAttemptMarksTheNotificationAsFailed() {
        pending(3);
        enabledAndFailing();

        dispatcher.dispatch();

        verify(store).markFailed(7L);
        assertThat(registry.get("orderflow.notifications").tag("result", "failed").counter().count()).isEqualTo(1);
    }

    private void pending(int attempts) {
        when(store.claimDue(any(), any(), ArgumentMatchers.anyInt())).thenReturn(List.of(
                new PendingNotification(7L, 1L, 5L, OrderEvent.Type.CREATED, BigDecimal.TEN, "USD", attempts)));
    }

    private void enabledAndFailing() {
        when(store.isEmailEnabled()).thenReturn(true);
        when(store.isEmailEnabledFor(5L)).thenReturn(true);
        when(users.findEmail(5L)).thenReturn(Optional.of("ana@test.local"));
        doThrow(new MailSendException("smtp down")).when(mailSender)
                .send(ArgumentMatchers.<SimpleMailMessage>any());
    }
}
