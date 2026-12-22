package io.github.cesarurbinah.orderflow.common.error;

/** Las credenciales no permiten identificar al usuario (401). */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
