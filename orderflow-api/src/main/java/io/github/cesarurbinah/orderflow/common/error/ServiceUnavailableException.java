package io.github.cesarurbinah.orderflow.common.error;

/** Un servicio necesario no responde (503). */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
