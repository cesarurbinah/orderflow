package io.github.cesarurbinah.orderflow.security;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("orderflow.security")
public record SecurityProperties(
        String jwtSecret,
        @DefaultValue("PT1H") Duration tokenTtl,
        String adminEmail,
        String adminPassword) {
}
