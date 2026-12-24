package io.github.cesarurbinah.orderflow.notifications;

import java.math.BigDecimal;

import io.github.cesarurbinah.orderflow.orders.OrderEvent;

record PendingNotification(long id, long orderId, long userId, OrderEvent.Type type, BigDecimal total,
        String currency, int attempts) {
}
