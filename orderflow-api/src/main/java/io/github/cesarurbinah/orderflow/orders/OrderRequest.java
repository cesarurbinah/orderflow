package io.github.cesarurbinah.orderflow.orders;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record OrderRequest(@NotEmpty @Size(max = 50) List<@NotNull @Valid OrderLineRequest> lines) {
}
