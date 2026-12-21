package io.github.cesarurbinah.orderflow.common.error;

/** La petición es sintácticamente válida pero rompe una regla de negocio (400). */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
