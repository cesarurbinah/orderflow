package io.github.cesarurbinah.orderflow.security;

import java.time.Instant;

/** La clave completa solo se ve en esta respuesta. */
public record CreatedApiKey(Long id, String key, Instant expiresAt) {
}
