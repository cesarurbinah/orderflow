package io.github.cesarurbinah.orderflow.inventory;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import io.github.cesarurbinah.orderflow.common.OptimisticRetry;
import io.github.cesarurbinah.orderflow.common.PageResponse;

/**
 * Punto de entrada HTTP del módulo. Cada operación se reintenta si otra transacción
 * se adelantó sobre el mismo producto.
 */
@Service
public class InventoryService {

    private final StockTransactions transactions;

    public InventoryService(StockTransactions transactions) {
        this.transactions = transactions;
    }

    public StockResponse apply(Long productId, StockOperation operation) {
        return OptimisticRetry.execute(() -> transactions.apply(productId, operation));
    }

    public StockResponse get(Long productId) {
        return transactions.get(productId);
    }

    public PageResponse<StockMovementResponse> movements(Long productId, Pageable pageable) {
        return transactions.movements(productId, pageable);
    }
}
