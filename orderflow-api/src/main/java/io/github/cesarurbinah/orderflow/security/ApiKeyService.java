package io.github.cesarurbinah.orderflow.security;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.common.error.ForbiddenException;
import io.github.cesarurbinah.orderflow.common.error.ResourceNotFoundException;

/** Claves de larga duración y revocables para clientes MCP, que no saben renovar un JWT. */
@Component
class ApiKeyService {

    private static final String PREFIX = "of_";
    private static final int MAX_ACTIVE_KEYS = 5;
    private static final int DEFAULT_DAYS = 30;

    private final JdbcClient jdbc;
    private final UserDirectory users;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    ApiKeyService(JdbcClient jdbc, UserDirectory users, Clock clock) {
        this.jdbc = jdbc;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public CreatedApiKey create(Long userId, ApiKeyRequest request) {
        if (!users.isEmailVerified(userId)) {
            throw new ForbiddenException("Verify your email before creating API keys");
        }
        // Bloquea al usuario: dos peticiones simultáneas no pueden pasarse del máximo.
        jdbc.sql("SELECT id FROM app_user WHERE id = :userId FOR UPDATE")
                .param("userId", userId)
                .query(Long.class)
                .single();
        Instant now = clock.instant();
        int active = jdbc.sql("""
                SELECT count(*) FROM api_key
                WHERE user_id = :userId AND revoked_at IS NULL AND expires_at > :now
                """)
                .param("userId", userId)
                .param("now", utc(now))
                .query(Integer.class)
                .single();
        if (active >= MAX_ACTIVE_KEYS) {
            throw new ConflictException("Revoke an API key before creating another one");
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String key = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = now.plus(Duration.ofDays(
                request.expiresInDays() == null ? DEFAULT_DAYS : request.expiresInDays()));
        Long id = jdbc.sql("""
                INSERT INTO api_key (user_id, name, token_hash, created_at, expires_at)
                VALUES (:userId, :name, :hash, :now, :expiresAt)
                RETURNING id
                """)
                .param("userId", userId)
                .param("name", request.name().strip())
                .param("hash", Sha256.hex(key))
                .param("now", utc(now))
                .param("expiresAt", utc(expiresAt))
                .query(Long.class)
                .single();
        return new CreatedApiKey(id, key, expiresAt);
    }

    public List<ApiKeyResponse> list(Long userId) {
        return jdbc.sql("""
                SELECT id, name, created_at, expires_at, revoked_at FROM api_key
                WHERE user_id = :userId ORDER BY id DESC
                """)
                .param("userId", userId)
                .query((rs, row) -> new ApiKeyResponse(rs.getLong("id"), rs.getString("name"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("expires_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("revoked_at") != null))
                .list();
    }

    public void revoke(Long userId, Long id) {
        int found = jdbc.sql("""
                UPDATE api_key SET revoked_at = COALESCE(revoked_at, :now)
                WHERE id = :id AND user_id = :userId
                """)
                .param("now", utc(clock.instant()))
                .param("id", id)
                .param("userId", userId)
                .update();
        if (found == 0) {
            throw new ResourceNotFoundException("API key not found: " + id);
        }
    }

    public void revokeAll(Long userId) {
        jdbc.sql("UPDATE api_key SET revoked_at = :now WHERE user_id = :userId AND revoked_at IS NULL")
                .param("now", utc(clock.instant()))
                .param("userId", userId)
                .update();
    }

    /** Identifica al dueño de una clave vigente. La autoridad no concede ningún rol de la API. */
    public OAuth2AuthenticatedPrincipal authenticate(String key) {
        String userId = jdbc.sql("""
                SELECT user_id FROM api_key
                WHERE token_hash = :hash AND revoked_at IS NULL AND expires_at > :now
                """)
                .param("hash", Sha256.hex(key))
                .param("now", utc(clock.instant()))
                .query(Long.class)
                .optional()
                .map(String::valueOf)
                .orElseThrow(() -> new BadOpaqueTokenException("Invalid API key"));
        return new DefaultOAuth2AuthenticatedPrincipal(userId, Map.of("sub", userId),
                List.of(new SimpleGrantedAuthority("MCP")));
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
