package io.github.cesarurbinah.orderflow.orders;

/** PENDING (stock reservado) pasa a CONFIRMED, CANCELLED o EXPIRED; los tres son finales. */
public enum OrderStatus {
    PENDING, CONFIRMED, CANCELLED, EXPIRED
}
