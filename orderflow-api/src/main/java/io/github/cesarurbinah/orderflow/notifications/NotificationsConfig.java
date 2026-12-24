package io.github.cesarurbinah.orderflow.notifications;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import io.github.cesarurbinah.orderflow.orders.OrderEvent;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;

@Configuration
@EnableConfigurationProperties(NotificationProperties.class)
class NotificationsConfig {

    static final String DEAD_LETTER_TOPIC = OrderEvent.TOPIC + "-dlt";

    /** Mismas particiones que el topic original: el mensaje fallido conserva la suya. */
    @Bean
    NewTopic orderEventsDeadLetterTopic() {
        return TopicBuilder.name(DEAD_LETTER_TOPIC).partitions(3).replicas(1).build();
    }

    /** Dos reintentos y, si sigue fallando, el mensaje se aparta para no bloquear la partición. */
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> template) {
        return new DefaultErrorHandler(new DeadLetterPublishingRecoverer(template), new FixedBackOff(1000, 2));
    }

    @Bean
    MeterBinder pendingNotificationsGauge(NotificationStore store) {
        return registry -> Gauge.builder("orderflow.notifications.pending", store, NotificationStore::countPending)
                .description("Emails waiting to be sent")
                .register(registry);
    }
}
