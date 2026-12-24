package io.github.cesarurbinah.orderflow.orders;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import io.github.cesarurbinah.orderflow.common.OptimisticRetry;
import io.github.cesarurbinah.orderflow.common.PageResponse;
import io.github.cesarurbinah.orderflow.security.CurrentUser;

/** Los reintentos envuelven la transacción completa del pedido, no cada reserva por separado. */
@Service
public class OrderService {

    private final OrderTransactions transactions;

    public OrderService(OrderTransactions transactions) {
        this.transactions = transactions;
    }

    public OrderResponse create(OrderRequest request, CurrentUser user) {
        return OptimisticRetry.execute(() -> transactions.create(request, user.id()));
    }

    public OrderResponse confirm(Long id) {
        return OptimisticRetry.execute(() -> transactions.confirm(id));
    }

    public OrderResponse cancel(Long id, CurrentUser user) {
        return OptimisticRetry.execute(() -> transactions.cancel(id, user));
    }

    /** Uso interno de la tarea programada; no se expone en la API. */
    boolean expire(Long id) {
        return OptimisticRetry.execute(() -> transactions.expire(id));
    }

    public OrderResponse get(Long id, CurrentUser user) {
        return transactions.get(id, user);
    }

    public PageResponse<OrderResponse> list(OrderStatus status, Pageable pageable, CurrentUser user) {
        return transactions.list(status, pageable, user);
    }
}
