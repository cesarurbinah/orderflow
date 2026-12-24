package io.github.cesarurbinah.orderflow.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;

@Configuration
class OutboxMetricsConfig {

    /** Si crece y no baja, los eventos no están llegando a Kafka. */
    @Bean
    MeterBinder outboxPendingGauge(JdbcClient jdbc) {
        return registry -> Gauge.builder("orderflow.outbox.pending", jdbc,
                        client -> client.sql("SELECT count(*) FROM event_publication").query(Long.class).single())
                .description("Events not yet delivered to Kafka")
                .register(registry);
    }
}
