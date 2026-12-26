package io.github.cesarurbinah.orderflow.orders;

/** @param replayed el pedido ya existía para esa Idempotency-Key y no se creó otro */
public record OrderCreation(OrderResponse order, boolean replayed) {
}
