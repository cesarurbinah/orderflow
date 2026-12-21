package io.github.cesarurbinah.orderflow.inventory;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import io.github.cesarurbinah.orderflow.common.PageResponse;
import io.github.cesarurbinah.orderflow.common.error.ConflictException;

/**
 * Punto de entrada del módulo. Aplica una operación con bloqueo optimista y, si otra transacción
 * se adelantó sobre el mismo producto, reintenta con datos frescos un número acotado de veces.
 */
@Service
public class InventoryService {

    static final int MAX_ATTEMPTS = 10;

    private final StockTransactions transactions;

    public InventoryService(StockTransactions transactions) {
        this.transactions = transactions;
    }

    public StockResponse apply(Long productId, StockOperation operation) {
        for (int attempt = 1; ; attempt++) {
            try {
                return transactions.apply(productId, operation);
            } catch (OptimisticLockingFailureException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw new ConflictException("Stock of product " + productId
                            + " is being modified concurrently, please retry");
                }
            }
        }
    }

    public StockResponse get(Long productId) {
        return transactions.get(productId);
    }

    public PageResponse<StockMovementResponse> movements(Long productId, Pageable pageable) {
        return transactions.movements(productId, pageable);
    }
}
