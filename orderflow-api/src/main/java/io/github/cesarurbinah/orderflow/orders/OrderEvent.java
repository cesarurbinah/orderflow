package io.github.cesarurbinah.orderflow.orders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.springframework.modulith.events.Externalized;

/**
 * Lo que el módulo de pedidos cuenta al resto. Se publica en Kafka con el id del pedido como clave,
 * así los eventos de un mismo pedido comparten partición. No lleva datos personales.
 */
@Externalized(OrderEvent.TOPIC + "::#{#this.orderId().toString()}")
public record OrderEvent(UUID eventId, Type type, Long orderId, Long customerId, BigDecimal total,
        String currency, Instant occurredAt) {

    public static final String TOPIC = "orderflow.order-events";

    public enum Type {
        CREATED, CONFIRMED, CANCELLED, EXPIRED
    }

    static OrderEvent of(PurchaseOrder order, Type type, Instant now) {
        return new OrderEvent(UUID.randomUUID(), type, order.getId(), order.getCustomerId(),
                order.total().amount(), order.getCurrency().getCurrencyCode(), now);
    }
}
