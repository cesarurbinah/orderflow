package io.github.cesarurbinah.orderflow.security;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Un token de un solo uso. Los ya usados se conservan para detectar que alguien los reutilice. */
@Entity
@Table(name = "refresh_token")
class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "session_id", nullable = false, updatable = false)
    private Long sessionId;

    @Column(name = "token_hash", nullable = false, updatable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "used_at")
    private Instant usedAt;

    protected RefreshToken() { }

    RefreshToken(Long sessionId, String tokenHash, Instant now) {
        this.sessionId = sessionId;
        this.tokenHash = tokenHash;
        this.createdAt = now;
    }

    boolean isUsed() {
        return usedAt != null;
    }

    void markUsed(Instant now) {
        usedAt = now;
    }
}
