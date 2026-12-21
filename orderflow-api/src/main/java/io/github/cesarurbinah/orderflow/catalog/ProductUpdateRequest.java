package io.github.cesarurbinah.orderflow.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** El SKU es inmutable: por eso no forma parte de la actualización. */
public record ProductUpdateRequest(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 1000) String description,
        @NotNull @Valid PriceRequest price,
        @NotNull Long categoryId) {
}
