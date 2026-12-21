package io.github.cesarurbinah.orderflow.common.error;

/** La operación choca con el estado actual, por ejemplo un valor único repetido (409). */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
