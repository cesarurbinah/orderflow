package io.github.cesarurbinah.orderflow.common;

import java.util.function.Supplier;

import org.springframework.dao.OptimisticLockingFailureException;

import io.github.cesarurbinah.orderflow.common.error.ConflictException;

/**
 * Reintenta una operación cuando otra transacción modificó antes los mismos datos.
 * La acción debe abrir su propia transacción: cada intento tiene que leer datos frescos.
 */
public final class OptimisticRetry {

    public static final int MAX_ATTEMPTS = 10;

    private OptimisticRetry() { }

    public static <T> T execute(Supplier<T> action) {
        for (int attempt = 1; ; attempt++) {
            try {
                return action.get();
            } catch (OptimisticLockingFailureException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw new ConflictException("The resource is being modified concurrently, please retry");
                }
            }
        }
    }
}
