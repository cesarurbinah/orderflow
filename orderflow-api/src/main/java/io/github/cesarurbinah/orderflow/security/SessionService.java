package io.github.cesarurbinah.orderflow.security;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Sesiones con refresh tokens rotativos: cada token sirve una sola vez. */
@Component
class SessionService {

    record Issued(Long userId, String refreshToken, long expiresInSeconds) {
    }

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);
    private static final int TOKEN_BYTES = 32;

    private final AuthSessionRepository sessions;
    private final RefreshTokenRepository tokens;
    private final SecurityProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    SessionService(AuthSessionRepository sessions, RefreshTokenRepository tokens, SecurityProperties properties,
            Clock clock) {
        this.sessions = sessions;
        this.tokens = tokens;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public Issued open(Long userId) {
        Instant now = clock.instant();
        AuthSession session = sessions.save(new AuthSession(userId, now, now.plus(properties.refreshTokenTtl())));
        return issue(session, now);
    }

    /**
     * Cambia un token por el siguiente. Devuelve vacío si no es válido, en vez de lanzar una
     * excepción: la revocación por reutilización tiene que confirmarse, no deshacerse.
     */
    @Transactional
    public Optional<Issued> rotate(String refreshToken) {
        String hash = Sha256.hex(refreshToken);
        Optional<AuthSession> locked = lockSessionOf(hash);
        Instant now = clock.instant();
        if (locked.isEmpty() || !locked.get().isActive(now)) {
            return Optional.empty();
        }
        AuthSession session = locked.get();
        RefreshToken current = tokens.findByTokenHash(hash).orElseThrow();
        if (current.isUsed()) {
            // Alguien más tiene una copia: no se sabe quién es el legítimo, así que se cierra la sesión.
            session.revoke(now);
            log.warn("Refresh token reused: session {} of user {} revoked", session.getId(), session.getUserId());
            return Optional.empty();
        }
        current.markUsed(now);
        return Optional.of(issue(session, now));
    }

    @Transactional
    public void revoke(String refreshToken) {
        lockSessionOf(Sha256.hex(refreshToken)).ifPresent(session -> session.revoke(clock.instant()));
    }

    @Scheduled(fixedDelayString = "${orderflow.security.session-cleanup-interval}",
            initialDelayString = "${orderflow.security.session-cleanup-interval}")
    @Transactional
    public void purgeExpired() {
        int deleted = sessions.deleteExpired(clock.instant());
        if (deleted > 0) {
            log.info("Deleted {} expired sessions", deleted);
        }
    }

    private Optional<AuthSession> lockSessionOf(String hash) {
        return tokens.findSessionId(hash).flatMap(sessions::findForUpdate);
    }

    private Issued issue(AuthSession session, Instant now) {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.save(new RefreshToken(session.getId(), Sha256.hex(token), now));
        return new Issued(session.getUserId(), token, Duration.between(now, session.getExpiresAt()).toSeconds());
    }
}
