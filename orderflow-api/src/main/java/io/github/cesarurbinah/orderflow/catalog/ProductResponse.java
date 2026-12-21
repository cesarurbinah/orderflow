package io.github.cesarurbinah.orderflow.catalog;

import java.time.Instant;

public record ProductResponse(
        Long id,
        String sku,
        String name,
        String description,
        PriceResponse price,
        Long categoryId,
        String categoryName,
        boolean active,
        Instant createdAt,
        Instant updatedAt) {

    public static ProductResponse from(Product product) {
        Category category = product.getCategory();
        return new ProductResponse(product.getId(), product.getSku(), product.getName(),
                product.getDescription(), PriceResponse.from(product.price()),
                category.getId(), category.getName(), product.isActive(),
                product.getCreatedAt(), product.getUpdatedAt());
    }
}
