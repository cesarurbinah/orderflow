package io.github.cesarurbinah.orderflow.security;

public record TokenResponse(String accessToken, String tokenType, long expiresIn,
        String refreshToken, long refreshExpiresIn) {
}
