package io.github.cesarurbinah.orderflow.security;

public record AccountResponse(String email, Role role, boolean emailVerified) {
}
