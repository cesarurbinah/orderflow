package io.github.cesarurbinah.orderflow.inventory;

import java.time.Clock;
import java.time.Instant;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.github.cesarurbinah.orderflow.catalog.ProductResponse;
import io.github.cesarurbinah.orderflow.catalog.ProductService;
import io.github.cesarurbinah.orderflow.common.PageResponse;
import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Reserve;

/**
 * Cada método es UNA transacción. Vive en un bean aparte de {@link InventoryService} para que
 * los reintentos ocurran fuera de la transacción: reintentar dentro de la misma no sirve, porque
 * Hibernate seguiría con la entidad obsoleta.
 */
@Component
@Transactional
public class StockTransactions {

    private final StockRepository stocks;
    private final StockMovementRepository movements;
    private final ProductService productService;
    private final Clock clock;

    public StockTransactions(StockRepository stocks, StockMovementRepository movements,
            ProductService productService, Clock clock) {
        this.stocks = stocks;
        this.movements = movements;
        this.productService = productService;
        this.clock = clock;
    }

    public StockResponse apply(Long productId, StockOperation operation) {
        ProductResponse product = productService.get(productId);
        if (operation instanceof Reserve && !product.active()) {
            throw new ConflictException("Product " + productId + " is inactive and cannot be reserved");
        }
        Instant now = clock.instant();
        Stock stock = stocks.findById(productId).orElseGet(() -> createStock(productId, now));
        stock.apply(operation, now);
        stocks.save(stock);
        movements.save(new StockMovement(productId, operation, now));
        return StockResponse.from(stock);
    }

    /** Primer movimiento del producto: dos peticiones simultáneas acaban compartiendo la misma fila. */
    private Stock createStock(Long productId, Instant now) {
        stocks.insertIfAbsent(productId, now);
        return stocks.findById(productId).orElseThrow();
    }

    @Transactional(readOnly = true)
    public StockResponse get(Long productId) {
        productService.get(productId);
        return stocks.findById(productId)
                .map(StockResponse::from)
                .orElseGet(() -> StockResponse.empty(productId));
    }

    @Transactional(readOnly = true)
    public PageResponse<StockMovementResponse> movements(Long productId, Pageable pageable) {
        productService.get(productId);
        // Siempre del más reciente al más antiguo: el orden no lo decide el cliente.
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "id"));
        return PageResponse.from(movements.findByProductId(productId, newestFirst)
                .map(StockMovementResponse::from));
    }
}
