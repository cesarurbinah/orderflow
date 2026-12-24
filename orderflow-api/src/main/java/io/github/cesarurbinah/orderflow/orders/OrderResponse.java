package io.github.cesarurbinah.orderflow.orders;

import java.time.Instant;
import java.util.List;

import io.github.cesarurbinah.orderflow.catalog.PriceResponse;
import io.github.cesarurbinah.orderflow.common.Money;

public record OrderResponse(Long id, OrderStatus status, List<OrderLineResponse> lines, PriceResponse total,
        Instant createdAt, Instant updatedAt, Instant expiresAt) {

    public static OrderResponse from(PurchaseOrder order) {
        List<OrderLineResponse> lines = order.getLines().stream()
                .map(line -> {
                    Money unitPrice = new Money(line.getUnitPrice(), order.getCurrency());
                    return new OrderLineResponse(line.getProductId(), line.getSku(), line.getProductName(),
                            line.getQuantity(), PriceResponse.from(unitPrice),
                            PriceResponse.from(unitPrice.times(line.getQuantity())));
                })
                .toList();
        return new OrderResponse(order.getId(), order.getStatus(), lines, PriceResponse.from(order.total()),
                order.getCreatedAt(), order.getUpdatedAt(), order.getExpiresAt());
    }
}
