package io.github.cesarurbinah.orderflow.orders;

import io.github.cesarurbinah.orderflow.catalog.PriceResponse;

public record OrderLineResponse(Long productId, String sku, String productName, int quantity,
        PriceResponse unitPrice, PriceResponse lineTotal) {
}
