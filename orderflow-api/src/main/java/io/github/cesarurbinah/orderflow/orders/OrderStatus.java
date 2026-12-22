package io.github.cesarurbinah.orderflow.orders;

/** PENDING (stock reservado) pasa a CONFIRMED o a CANCELLED; ambos estados son finales. */
public enum OrderStatus {
    PENDING, CONFIRMED, CANCELLED
}
