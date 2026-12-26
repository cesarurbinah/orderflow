package io.github.cesarurbinah.orderflow.orders;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import io.github.cesarurbinah.orderflow.common.error.ConflictException;

/** Cuántos pedidos sin confirmar puede tener un cliente a la vez, para que no acapare el stock. */
@Component
class PendingOrderLimit {

    /** Primer número del bloqueo consultivo de PostgreSQL; distingue estos de cualquier otro. */
    private static final int LOCK_NAMESPACE = 1001;

    private final JdbcClient jdbc;
    private final PurchaseOrderRepository orders;
    private final int max;

    PendingOrderLimit(JdbcClient jdbc, PurchaseOrderRepository orders,
            @Value("${orderflow.orders.max-pending-per-user}") int max) {
        this.jdbc = jdbc;
        this.orders = orders;
        this.max = max;
    }

    /**
     * Debe llamarse dentro de la transacción que crea el pedido. El bloqueo pone en fila los pedidos
     * simultáneos de un mismo cliente; sin él, todos contarían lo mismo y pasarían a la vez.
     */
    void check(Long customerId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:namespace, :customer)")
                .param("namespace", LOCK_NAMESPACE)
                .param("customer", customerId.intValue())
                .query((rs, row) -> true)
                .single();
        if (orders.countByCustomerIdAndStatus(customerId, OrderStatus.PENDING) >= max) {
            throw new ConflictException(
                    "You already have " + max + " pending orders; confirm or cancel one first");
        }
    }
}
