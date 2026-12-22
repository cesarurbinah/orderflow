package io.github.cesarurbinah.orderflow.orders;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record OrderLineRequest(@NotNull Long productId, @Min(1) @Max(10_000) int quantity) {
}
