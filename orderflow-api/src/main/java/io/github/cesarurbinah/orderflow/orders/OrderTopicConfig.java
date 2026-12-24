package io.github.cesarurbinah.orderflow.orders;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
class OrderTopicConfig {

    @Bean
    NewTopic orderEventsTopic() {
        return TopicBuilder.name(OrderEvent.TOPIC).partitions(3).replicas(1).build();
    }
}
