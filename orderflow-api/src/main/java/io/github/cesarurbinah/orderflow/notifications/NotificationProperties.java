package io.github.cesarurbinah.orderflow.notifications;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("orderflow.notifications")
public record NotificationProperties(String mailFrom, int maxAttempts, Duration retryDelay) {

    public NotificationProperties {
        if (mailFrom == null || mailFrom.isBlank() || maxAttempts < 1
                || retryDelay == null || !retryDelay.isPositive()) {
            throw new IllegalArgumentException("Invalid notification settings");
        }
    }
}
