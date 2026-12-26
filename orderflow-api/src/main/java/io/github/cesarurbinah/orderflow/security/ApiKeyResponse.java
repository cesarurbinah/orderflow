package io.github.cesarurbinah.orderflow.security;

import java.time.Instant;

public record ApiKeyResponse(Long id, String name, Instant createdAt, Instant expiresAt, boolean revoked) {
}
