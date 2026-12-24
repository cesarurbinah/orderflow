package io.github.cesarurbinah.orderflow.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class SessionServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-15T10:00:00Z");

    private final AuthSessionRepository sessions = mock(AuthSessionRepository.class);
    private final RefreshTokenRepository tokens = mock(RefreshTokenRepository.class);
    private final SessionService service = new SessionService(sessions, tokens,
            new SecurityProperties(null, Duration.ofMinutes(15), Duration.ofDays(7), null, null),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void reusingATokenRevokesTheWholeSession() {
        AuthSession session = existingSession(NOW.plusSeconds(60));
        RefreshToken used = new RefreshToken(1L, Sha256.hex("old"), NOW.minusSeconds(60));
        used.markUsed(NOW.minusSeconds(30));
        when(tokens.findByTokenHash(Sha256.hex("old"))).thenReturn(Optional.of(used));

        assertThat(service.rotate("old")).isEmpty();

        assertThat(session.isActive(NOW)).isFalse();
        verify(tokens, never()).save(any());
    }

    @Test
    void anExpiredSessionCannotBeRenewed() {
        existingSession(NOW);

        assertThat(service.rotate("old")).isEmpty();

        verify(tokens, never()).save(any());
    }

    private AuthSession existingSession(Instant expiresAt) {
        AuthSession session = new AuthSession(5L, NOW.minusSeconds(120), expiresAt);
        when(tokens.findSessionId(Sha256.hex("old"))).thenReturn(Optional.of(1L));
        when(sessions.findForUpdate(1L)).thenReturn(Optional.of(session));
        return session;
    }
}
