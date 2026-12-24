package io.github.cesarurbinah.orderflow.notifications;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import io.github.cesarurbinah.orderflow.security.UserDirectory;

/**
 * Envía los avisos pendientes. La entrega es "al menos una vez": si la aplicación se cae justo
 * después de enviar y antes de anotarlo, el correo se repite.
 */
@Component
class EmailDispatcher {

    private static final int BATCH_SIZE = 20;
    /** Holgado frente a lo que tarda un lote con los tiempos de espera SMTP configurados. */
    private static final Duration LEASE = Duration.ofMinutes(10);
    private static final Logger log = LoggerFactory.getLogger(EmailDispatcher.class);

    private final NotificationStore store;
    private final UserDirectory users;
    private final JavaMailSender mailSender;
    private final NotificationProperties properties;
    private final Clock clock;

    EmailDispatcher(NotificationStore store, UserDirectory users, JavaMailSender mailSender,
            NotificationProperties properties, Clock clock) {
        this.store = store;
        this.users = users;
        this.mailSender = mailSender;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${orderflow.notifications.dispatch-interval}",
            initialDelayString = "${orderflow.notifications.dispatch-interval}")
    void dispatch() {
        Instant now = clock.instant();
        store.claimDue(now, now.plus(LEASE), BATCH_SIZE).forEach(this::deliver);
    }

    private void deliver(PendingNotification notification) {
        // Las preferencias se consultan al enviar: desactivar descarta también lo que estaba en cola.
        if (!store.isEmailEnabled() || !store.isEmailEnabledFor(notification.userId())) {
            store.markSkipped(notification.id());
            return;
        }
        Optional<String> email = users.findEmail(notification.userId());
        if (email.isEmpty()) {
            store.markSkipped(notification.id());
            return;
        }
        try {
            mailSender.send(compose(email.get(), notification));
            store.markSent(notification.id());
        } catch (MailException e) {
            log.warn("Could not send notification {} (attempt {})", notification.id(), notification.attempts(), e);
            if (notification.attempts() >= properties.maxAttempts()) {
                store.markFailed(notification.id());
            } else {
                // Espera creciente: 1x, 2x, 4x...
                long factor = 1L << Math.min(notification.attempts() - 1, 10);
                store.retryAt(notification.id(), clock.instant().plus(properties.retryDelay().multipliedBy(factor)));
            }
        }
    }

    private SimpleMailMessage compose(String email, PendingNotification notification) {
        String state = switch (notification.type()) {
            case CREATED -> "recibido";
            case CONFIRMED -> "confirmado";
            case CANCELLED -> "cancelado";
            case EXPIRED -> "vencido";
        };
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.mailFrom());
        message.setTo(email);
        message.setSubject("Pedido #" + notification.orderId() + " " + state);
        message.setText("Tu pedido #%d fue %s.%nTotal: %s %s".formatted(notification.orderId(), state,
                notification.total().stripTrailingZeros().toPlainString(), notification.currency()));
        return message;
    }
}
