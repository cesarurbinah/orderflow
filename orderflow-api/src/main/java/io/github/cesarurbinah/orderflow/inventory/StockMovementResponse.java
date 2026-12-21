package io.github.cesarurbinah.orderflow.inventory;

import java.time.Instant;

public record StockMovementResponse(Long id, OperationType operation, int quantity, Instant createdAt) {

    public static StockMovementResponse from(StockMovement movement) {
        return new StockMovementResponse(movement.getId(), movement.getOperation(),
                movement.getQuantity(), movement.getCreatedAt());
    }
}
