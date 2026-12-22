package io.github.cesarurbinah.orderflow.inventory;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record StockOperationRequest(
        @NotNull ManualOperationType type,
        @Min(1) @Max(1_000_000) int quantity) {

    public StockOperation toOperation() {
        return type.withQuantity(quantity);
    }
}
