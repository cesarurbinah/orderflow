package io.github.cesarurbinah.orderflow.notifications;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import io.github.cesarurbinah.orderflow.orders.OrderEvent;

@Repository
class NotificationStore {

    private final JdbcClient jdbc;
    private final Clock clock;

    NotificationStore(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Kafka puede entregar un evento más de una vez: el id del evento evita avisar dos veces. */
    void record(OrderEvent event) {
        jdbc.sql("""
                INSERT INTO notification (event_id, order_id, user_id, type, total_amount, currency,
                    status, attempts, next_attempt_at, created_at)
                VALUES (:eventId, :orderId, :userId, :type, :total, :currency, 'PENDING', 0, :now, :now)
                ON CONFLICT (event_id) DO NOTHING
                """)
                .param("eventId", event.eventId())
                .param("orderId", event.orderId())
                .param("userId", event.customerId())
                .param("type", event.type().name())
                .param("total", event.total())
                .param("currency", event.currency())
                .param("now", utc(clock.instant()))
                .update();
    }

    /**
     * Reserva un lote para esta instancia hasta {@code leaseUntil}. {@code SKIP LOCKED} impide que
     * dos instancias tomen el mismo aviso; si una se cae, el plazo vence y otra lo recoge.
     */
    List<PendingNotification> claimDue(Instant now, Instant leaseUntil, int limit) {
        return jdbc.sql("""
                UPDATE notification SET attempts = attempts + 1, next_attempt_at = :leaseUntil
                WHERE id IN (
                    SELECT id FROM notification
                    WHERE status = 'PENDING' AND next_attempt_at <= :now
                    ORDER BY next_attempt_at, id
                    LIMIT :limit
                    FOR UPDATE SKIP LOCKED)
                RETURNING id, order_id, user_id, type, total_amount, currency, attempts
                """)
                .param("leaseUntil", utc(leaseUntil))
                .param("now", utc(now))
                .param("limit", limit)
                .query((rs, row) -> new PendingNotification(rs.getLong("id"), rs.getLong("order_id"),
                        rs.getLong("user_id"), OrderEvent.Type.valueOf(rs.getString("type")),
                        rs.getBigDecimal("total_amount"), rs.getString("currency"), rs.getInt("attempts")))
                .list();
    }

    long countPending() {
        return jdbc.sql("SELECT count(*) FROM notification WHERE status = 'PENDING'")
                .query(Long.class)
                .single();
    }

    void markSent(long id) {
        jdbc.sql("UPDATE notification SET status = 'SENT', sent_at = :now WHERE id = :id")
                .param("now", utc(clock.instant()))
                .param("id", id)
                .update();
    }

    void markSkipped(long id) {
        setStatus(id, "SKIPPED");
    }

    void markFailed(long id) {
        setStatus(id, "FAILED");
    }

    void retryAt(long id, Instant when) {
        jdbc.sql("UPDATE notification SET next_attempt_at = :when WHERE id = :id")
                .param("when", utc(when))
                .param("id", id)
                .update();
    }

    boolean isEmailEnabled() {
        return jdbc.sql("SELECT email_enabled FROM notification_settings WHERE id = 1")
                .query(Boolean.class)
                .single();
    }

    void setEmailEnabled(boolean enabled) {
        jdbc.sql("UPDATE notification_settings SET email_enabled = :enabled WHERE id = 1")
                .param("enabled", enabled)
                .update();
    }

    /** Sin preferencia guardada, el usuario recibe correos. */
    boolean isEmailEnabledFor(long userId) {
        return jdbc.sql("SELECT email_enabled FROM notification_preference WHERE user_id = :userId")
                .param("userId", userId)
                .query(Boolean.class)
                .optional()
                .orElse(true);
    }

    void setEmailEnabledFor(long userId, boolean enabled) {
        jdbc.sql("""
                INSERT INTO notification_preference (user_id, email_enabled, updated_at)
                VALUES (:userId, :enabled, :now)
                ON CONFLICT (user_id) DO UPDATE
                SET email_enabled = excluded.email_enabled, updated_at = excluded.updated_at
                """)
                .param("userId", userId)
                .param("enabled", enabled)
                .param("now", utc(clock.instant()))
                .update();
    }

    private void setStatus(long id, String status) {
        jdbc.sql("UPDATE notification SET status = :status WHERE id = :id")
                .param("status", status)
                .param("id", id)
                .update();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
