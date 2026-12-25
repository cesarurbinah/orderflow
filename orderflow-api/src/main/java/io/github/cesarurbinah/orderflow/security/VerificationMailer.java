package io.github.cesarurbinah.orderflow.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Envía en segundo plano para que un SMTP lento no frene el registro. Si falla, el usuario puede
 * pedir otro enlace. Es un correo de la cuenta: no depende de las preferencias de notificación.
 */
@Component
class VerificationMailer {

    private static final Logger log = LoggerFactory.getLogger(VerificationMailer.class);

    private final JavaMailSender mailSender;
    private final String from;

    VerificationMailer(JavaMailSender mailSender, @Value("${orderflow.notifications.mail-from}") String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    @Async
    @EventListener
    public void send(VerificationEmail email) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email.to());
        message.setSubject("Confirma tu correo en OrderFlow");
        message.setText("Para poder hacer pedidos, confirma tu correo abriendo este enlace:%n%n%s%n%n"
                .formatted(email.link()) + "Si no creaste esta cuenta, ignora este mensaje.");
        try {
            mailSender.send(message);
        } catch (MailException e) {
            log.warn("Could not send a verification email", e);
        }
    }
}
