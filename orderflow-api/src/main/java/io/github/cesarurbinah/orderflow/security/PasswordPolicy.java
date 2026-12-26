package io.github.cesarurbinah.orderflow.security;

import java.nio.charset.StandardCharsets;

import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;

final class PasswordPolicy {

    private static final int MIN_LENGTH = 8;
    /** BCrypt solo usa los primeros 72 bytes de una contraseña. */
    private static final int MAX_BYTES = 72;

    private PasswordPolicy() { }

    static boolean tooLong(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
    }

    static void require(String password) {
        if (password.isBlank() || password.length() < MIN_LENGTH || tooLong(password)) {
            throw new InvalidRequestException(
                    "Password must have at least " + MIN_LENGTH + " characters and at most " + MAX_BYTES + " bytes");
        }
    }
}
