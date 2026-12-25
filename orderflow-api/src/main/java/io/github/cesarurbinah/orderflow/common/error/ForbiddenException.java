package io.github.cesarurbinah.orderflow.common.error;

/** El usuario está identificado pero todavía no puede hacer esto (403). */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
