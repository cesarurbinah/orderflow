package io.github.cesarurbinah.orderflow.orders;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import io.github.cesarurbinah.orderflow.common.OptimisticRetry;
import io.github.cesarurbinah.orderflow.common.PageResponse;

/** Los reintentos envuelven la transacción completa del pedido, no cada reserva por separado. */
@Service
public class OrderService {

    private final OrderTransactions transactions;

    public OrderService(OrderTransactions transactions) {
        this.transactions = transactions;
    }

    public OrderResponse create(OrderRequest request) {
        return OptimisticRetry.execute(() -> transactions.create(request));
    }

    public OrderResponse confirm(Long id) {
        return OptimisticRetry.execute(() -> transactions.confirm(id));
    }

    public OrderResponse cancel(Long id) {
        return OptimisticRetry.execute(() -> transactions.cancel(id));
    }

    public OrderResponse get(Long id) {
        return transactions.get(id);
    }

    public PageResponse<OrderResponse> list(OrderStatus status, Pageable pageable) {
        return transactions.list(status, pageable);
    }
}
