package io.github.cesarurbinah.orderflow.orders;

import java.time.Clock;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Libera el stock de los pedidos que nadie confirmó a tiempo. Cada pedido vence en su propia
 * transacción. Con varias instancias no hace falta un bloqueo global: la versión del pedido
 * garantiza que solo una de ellas libere su stock.
 */
@Component
class OrderExpirationJob {

    static final int BATCH_SIZE = 100;

    private static final Logger log = LoggerFactory.getLogger(OrderExpirationJob.class);

    private final PurchaseOrderRepository orders;
    private final OrderService service;
    private final Clock clock;

    OrderExpirationJob(PurchaseOrderRepository orders, OrderService service, Clock clock) {
        this.orders = orders;
        this.service = service;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${orderflow.orders.expiration-check-interval}",
            initialDelayString = "${orderflow.orders.expiration-check-interval}")
    void expireDueOrders() {
        List<Long> due;
        int expired;
        do {
            due = orders.findDueIds(clock.instant(), Limit.of(BATCH_SIZE));
            expired = 0;
            for (Long id : due) {
                if (expireSafely(id)) {
                    expired++;
                }
            }
            // Si un lote entero falla se deja para la siguiente pasada, en vez de insistir sin fin.
        } while (due.size() == BATCH_SIZE && expired > 0);
    }

    private boolean expireSafely(Long id) {
        try {
            boolean expired = service.expire(id);
            if (expired) {
                log.info("Order {} expired and its stock was released", id);
            }
            return expired;
        } catch (RuntimeException e) {
            log.warn("Could not expire order {}; it will be retried", id, e);
            return false;
        }
    }
}
