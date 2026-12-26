package io.github.cesarurbinah.orderflow.orders;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;

/** Qué pedido produjo cada Idempotency-Key. Las claves son propias de cada usuario. */
@Component
class IdempotencyStore {

    record Stored(String fingerprint, Long orderId) {
    }

    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9._:-]{1,100}");

    private final JdbcClient jdbc;
    private final Clock clock;
    private final Duration ttl;

    IdempotencyStore(JdbcClient jdbc, Clock clock, @Value("${orderflow.orders.idempotency-ttl}") Duration ttl) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.ttl = ttl;
    }

    static void validate(String key) {
        if (!VALID_KEY.matcher(key).matches()) {
            throw new InvalidRequestException(
                    "Idempotency-Key must have 1 to 100 letters, digits, dots, colons, hyphens or underscores");
        }
    }

    /**
     * Debe llamarse dentro de la transacción del pedido. Si otra petición tiene la clave sin
     * confirmar, PostgreSQL hace esperar a esta; si aquella se deshace, esta toma la clave.
     */
    boolean claim(Long userId, String key, String fingerprint) {
        return jdbc.sql("""
                INSERT INTO idempotency_key (user_id, idem_key, fingerprint, created_at)
                VALUES (:userId, :key, :fingerprint, :now)
                ON CONFLICT (user_id, idem_key) DO NOTHING
                """)
                .param("userId", userId)
                .param("key", key)
                .param("fingerprint", fingerprint)
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .update() == 1;
    }

    Stored find(Long userId, String key) {
        return jdbc.sql("""
                SELECT fingerprint, order_id FROM idempotency_key
                WHERE user_id = :userId AND idem_key = :key
                """)
                .param("userId", userId)
                .param("key", key)
                .query((rs, row) -> new Stored(rs.getString("fingerprint"), rs.getLong("order_id")))
                .single();
    }

    void complete(Long userId, String key, Long orderId) {
        jdbc.sql("""
                UPDATE idempotency_key SET order_id = :orderId
                WHERE user_id = :userId AND idem_key = :key
                """)
                .param("orderId", orderId)
                .param("userId", userId)
                .param("key", key)
                .update();
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
    void purgeExpired() {
        jdbc.sql("DELETE FROM idempotency_key WHERE created_at < :limit")
                .param("limit", clock.instant().minus(ttl).atOffset(ZoneOffset.UTC))
                .update();
    }
}
