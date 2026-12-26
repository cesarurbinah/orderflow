package io.github.cesarurbinah.orderflow.security;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param expiresInDays 30 si no se indica */
public record ApiKeyRequest(@NotBlank @Size(max = 50) String name, @Min(1) @Max(90) Integer expiresInDays) {
}
