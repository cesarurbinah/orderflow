package io.github.cesarurbinah.orderflow.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequest(@NotBlank @Size(max = 200) String currentPassword,
        @NotBlank @Size(min = 8, max = 72) String newPassword) {
}
