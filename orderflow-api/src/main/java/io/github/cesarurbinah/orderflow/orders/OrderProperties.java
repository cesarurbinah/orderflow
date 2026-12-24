package io.github.cesarurbinah.orderflow.orders;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param pendingTtl tiempo que un pedido pendiente mantiene su stock reservado */
@ConfigurationProperties("orderflow.orders")
public record OrderProperties(Duration pendingTtl, Duration expirationCheckInterval) {

    public OrderProperties {
        if (pendingTtl == null || !pendingTtl.isPositive()
                || expirationCheckInterval == null || !expirationCheckInterval.isPositive()) {
            throw new IllegalArgumentException("Order TTL and check interval must be positive");
        }
    }
}
