package io.github.cesarurbinah.orderflow.inventory;

import java.time.Instant;

public record StockResponse(Long productId, int available, int reserved, Instant updatedAt) {

    public static StockResponse from(Stock stock) {
        return new StockResponse(stock.getProductId(), stock.getAvailable(), stock.getReserved(), stock.getUpdatedAt());
    }

    /** Un producto sin movimientos todavía no tiene fila de stock: se informa como cero. */
    public static StockResponse empty(Long productId) {
        return new StockResponse(productId, 0, 0, null);
    }
}
