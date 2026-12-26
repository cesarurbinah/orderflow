package io.github.cesarurbinah.orderflow.orders;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import io.github.cesarurbinah.orderflow.common.OptimisticRetry;
import io.github.cesarurbinah.orderflow.common.PageResponse;
import io.github.cesarurbinah.orderflow.common.error.ForbiddenException;
import io.github.cesarurbinah.orderflow.security.CurrentUser;
import io.github.cesarurbinah.orderflow.security.UserDirectory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/** Los reintentos envuelven la transacción completa del pedido, no cada reserva por separado. */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderTransactions transactions;
    private final UserDirectory users;
    private final Map<OrderEvent.Type, Counter> counters = new EnumMap<>(OrderEvent.Type.class);

    public OrderService(OrderTransactions transactions, MeterRegistry registry, UserDirectory users) {
        this.transactions = transactions;
        this.users = users;
        for (OrderEvent.Type type : OrderEvent.Type.values()) {
            counters.put(type, Counter.builder("orderflow.orders")
                    .description("Order state changes")
                    .tag("type", type.name().toLowerCase(Locale.ROOT))
                    .register(registry));
        }
    }

    public OrderResponse create(OrderRequest request, CurrentUser user) {
        return create(request, user, null).order();
    }

    /** Con una Idempotency-Key, repetir la petición devuelve el mismo pedido. */
    public OrderCreation create(OrderRequest request, CurrentUser user, String idempotencyKey) {
        // Los pedidos generan correos: sin verificar, se podría escribir a la dirección de otra persona.
        if (!users.isEmailVerified(user.id())) {
            throw new ForbiddenException("Verify your email before placing orders");
        }
        if (idempotencyKey != null) {
            IdempotencyStore.validate(idempotencyKey);
        }
        OrderCreation creation = OptimisticRetry
                .execute(() -> transactions.create(request, user.id(), idempotencyKey));
        // Se cuenta después de confirmar la transacción: un fallo o una repetición no suman.
        if (!creation.replayed()) {
            track(OrderEvent.Type.CREATED, creation.order().id());
        }
        return creation;
    }

    public OrderResponse confirm(Long id) {
        OrderResponse order = OptimisticRetry.execute(() -> transactions.confirm(id));
        track(OrderEvent.Type.CONFIRMED, order.id());
        return order;
    }

    public OrderResponse cancel(Long id, CurrentUser user) {
        OrderResponse order = OptimisticRetry.execute(() -> transactions.cancel(id, user));
        track(OrderEvent.Type.CANCELLED, order.id());
        return order;
    }

    /** Uso interno de la tarea programada; no se expone en la API. */
    boolean expire(Long id) {
        boolean expired = OptimisticRetry.execute(() -> transactions.expire(id));
        if (expired) {
            track(OrderEvent.Type.EXPIRED, id);
        }
        return expired;
    }

    public OrderResponse get(Long id, CurrentUser user) {
        return transactions.get(id, user);
    }

    public PageResponse<OrderResponse> list(OrderStatus status, Pageable pageable, CurrentUser user) {
        return transactions.list(status, pageable, user);
    }

    private void track(OrderEvent.Type type, Long orderId) {
        counters.get(type).increment();
        log.info("Order {} {}", orderId, type.name().toLowerCase(Locale.ROOT));
    }
}
