package io.github.cesarurbinah.orderflow.security;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.github.cesarurbinah.orderflow.common.error.UnauthorizedException;

/** Enlaces de un solo uso para demostrar que un correo es de quien registró la cuenta. */
@Component
class EmailVerificationService {

    private final JdbcClient jdbc;
    private final AppUserRepository users;
    private final AuthThrottle throttle;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final Duration ttl;
    private final String url;
    private final SecureRandom random = new SecureRandom();

    EmailVerificationService(JdbcClient jdbc, AppUserRepository users, AuthThrottle throttle,
            ApplicationEventPublisher events, Clock clock,
            @Value("${orderflow.verification.ttl}") Duration ttl,
            @Value("${orderflow.verification.url}") String url) {
        this.jdbc = jdbc;
        this.users = users;
        this.throttle = throttle;
        this.events = events;
        this.clock = clock;
        this.ttl = ttl;
        this.url = url;
    }

    public void sendTo(Long userId, String email) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.sql("""
                INSERT INTO email_verification (user_id, token_hash, expires_at)
                VALUES (:userId, :hash, :expiresAt)
                ON CONFLICT (user_id) DO UPDATE
                SET token_hash = excluded.token_hash, expires_at = excluded.expires_at
                """)
                .param("userId", userId)
                .param("hash", Sha256.hex(token))
                .param("expiresAt", clock.instant().plus(ttl).atOffset(ZoneOffset.UTC))
                .update();
        events.publishEvent(new VerificationEmail(email, url + "?token=" + token));
    }

    /** Borrar y leer en una sola sentencia impide que dos peticiones usen el mismo enlace. */
    @Transactional
    public boolean verify(String token) {
        Optional<Long> userId = jdbc.sql("""
                DELETE FROM email_verification WHERE token_hash = :hash AND expires_at > :now
                RETURNING user_id
                """)
                .param("hash", Sha256.hex(token))
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .optional();
        userId.flatMap(users::findById).ifPresent(user -> user.verifyEmail(clock.instant()));
        return userId.isPresent();
    }

    public void resend(Long userId) {
        AppUser user = find(userId);
        if (!user.isEmailVerified()) {
            throttle.checkVerificationEmail(userId);
            sendTo(userId, user.getEmail());
        }
    }

    public AccountResponse account(Long userId) {
        AppUser user = find(userId);
        return new AccountResponse(user.getEmail(), user.getRole(), user.isEmailVerified());
    }

    private AppUser find(Long userId) {
        return users.findById(userId).orElseThrow(() -> new UnauthorizedException("Unknown account"));
    }
}
