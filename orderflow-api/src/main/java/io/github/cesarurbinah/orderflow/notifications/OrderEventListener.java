package io.github.cesarurbinah.orderflow.notifications;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import io.github.cesarurbinah.orderflow.orders.OrderEvent;

/** Solo anota qué hay que avisar. El envío va aparte, para que un SMTP caído no frene el consumo. */
@Component
class OrderEventListener {

    private final NotificationStore store;

    OrderEventListener(NotificationStore store) {
        this.store = store;
    }

    @KafkaListener(topics = OrderEvent.TOPIC, groupId = "orderflow-notifications")
    void on(OrderEvent event) {
        // Los pedidos anteriores a la existencia de usuarios no tienen a quién avisar.
        if (event.customerId() != null) {
            store.record(event);
        }
    }
}
