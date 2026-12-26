package io.github.cesarurbinah.orderflow.security;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;
import io.github.cesarurbinah.orderflow.common.error.UnauthorizedException;

/**
 * Cambio y recuperación de contraseña. Al cambiarla se cierran las sesiones y se revocan las claves,
 * por si alguien más las tenía. BCrypt se calcula fuera de las transacciones.
 */
@Component
class PasswordService {

    private final JdbcClient jdbc;
    private final AppUserRepository users;
    private final AuthSessionRepository sessions;
    private final ApiKeyService apiKeys;
    private final AuthThrottle throttle;
    private final PasswordEncoder encoder;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final Duration ttl;
    private final String url;
    private final SecureRandom random = new SecureRandom();

    PasswordService(JdbcClient jdbc, AppUserRepository users, AuthSessionRepository sessions, ApiKeyService apiKeys,
            AuthThrottle throttle, PasswordEncoder encoder, TransactionTemplate transaction,
            ApplicationEventPublisher events, Clock clock,
            @Value("${orderflow.password-reset.ttl}") Duration ttl,
            @Value("${orderflow.password-reset.url}") String url) {
        this.jdbc = jdbc;
        this.users = users;
        this.sessions = sessions;
        this.apiKeys = apiKeys;
        this.throttle = throttle;
        this.encoder = encoder;
        this.transaction = transaction;
        this.events = events;
        this.clock = clock;
        this.ttl = ttl;
        this.url = url;
    }

    public void change(Long userId, String currentPassword, String newPassword) {
        throttle.checkPasswordChange(userId);
        AppUser user = users.findById(userId).orElseThrow(() -> new UnauthorizedException("Unknown account"));
        if (PasswordPolicy.tooLong(currentPassword) || !encoder.matches(currentPassword, user.getPasswordHash())) {
            throw new InvalidRequestException("Current password is incorrect");
        }
        PasswordPolicy.require(newPassword);
        String hash = encoder.encode(newPassword);
        transaction.executeWithoutResult(status -> {
            apply(userId, hash);
            jdbc.sql("DELETE FROM password_reset WHERE user_id = :userId").param("userId", userId).update();
        });
    }

    /** No dice si el correo existe: la respuesta es la misma en los dos casos. */
    public void forgot(String email, String clientIp) {
        throttle.checkPasswordReset(clientIp, email);
        users.findByEmail(AuthService.normalize(email)).ifPresent(user -> {
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            jdbc.sql("""
                    INSERT INTO password_reset (user_id, token_hash, expires_at)
                    VALUES (:userId, :hash, :expiresAt)
                    ON CONFLICT (user_id) DO UPDATE
                    SET token_hash = excluded.token_hash, expires_at = excluded.expires_at
                    """)
                    .param("userId", user.getId())
                    .param("hash", Sha256.hex(token))
                    .param("expiresAt", clock.instant().plus(ttl).atOffset(ZoneOffset.UTC))
                    .update();
            events.publishEvent(new PasswordResetEmail(user.getEmail(), url + "?token=" + token));
        });
    }

    /** Devuelve {@code false} si el enlace no existe, venció o ya se usó. */
    public boolean reset(String token, String newPassword) {
        PasswordPolicy.require(newPassword);
        String tokenHash = Sha256.hex(token);
        // Comprobación barata antes de gastar tiempo en BCrypt; la que vale es la del borrado.
        boolean exists = jdbc.sql("SELECT count(*) FROM password_reset WHERE token_hash = :hash")
                .param("hash", tokenHash)
                .query(Integer.class)
                .single() > 0;
        if (!exists) {
            return false;
        }
        String passwordHash = encoder.encode(newPassword);
        return transaction.execute(status -> {
            OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
            Optional<Long> userId = jdbc.sql("""
                    DELETE FROM password_reset WHERE token_hash = :hash AND expires_at > :now
                    RETURNING user_id
                    """)
                    .param("hash", tokenHash)
                    .param("now", now)
                    .query(Long.class)
                    .optional();
            userId.ifPresent(id -> {
                apply(id, passwordHash);
                // Haber abierto el enlace demuestra que el correo es suyo.
                users.findById(id).ifPresent(user -> user.verifyEmail(clock.instant()));
            });
            return userId.isPresent();
        });
    }

    private void apply(Long userId, String passwordHash) {
        users.findById(userId).ifPresent(user -> user.changePassword(passwordHash));
        sessions.revokeAllOf(userId, clock.instant());
        apiKeys.revokeAll(userId);
    }
}
