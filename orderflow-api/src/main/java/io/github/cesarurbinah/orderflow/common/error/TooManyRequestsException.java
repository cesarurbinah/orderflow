package io.github.cesarurbinah.orderflow.common.error;

import java.time.Duration;

/** Se superó el número de intentos permitido (429). */
public class TooManyRequestsException extends RuntimeException {

    private final Duration retryAfter;

    public TooManyRequestsException(Duration retryAfter) {
        super("Too many attempts, please try again later");
        this.retryAfter = retryAfter;
    }

    /** Redondeado hacia arriba, para no invitar a reintentar antes de tiempo. */
    public long retryAfterSeconds() {
        return Math.max(1, (retryAfter.toMillis() + 999) / 1000);
    }
}
