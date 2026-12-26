package io.github.cesarurbinah.orderflow.security;

import java.time.Duration;
import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("orderflow.rate-limit")
public record RateLimitProperties(Rule loginPerAccount, Rule loginPerIp, Rule registerPerIp,
        Rule verificationPerUser, Rule mcpPerUser) {

    public RateLimitProperties {
        Objects.requireNonNull(loginPerAccount, "login-per-account is required");
        Objects.requireNonNull(loginPerIp, "login-per-ip is required");
        Objects.requireNonNull(registerPerIp, "register-per-ip is required");
        Objects.requireNonNull(verificationPerUser, "verification-per-user is required");
        Objects.requireNonNull(mcpPerUser, "mcp-per-user is required");
    }

    /** Cuántos intentos se admiten dentro de cada ventana de tiempo. */
    public record Rule(int attempts, Duration window) {

        public Rule {
            if (attempts < 1 || window == null || window.toMillis() < 1) {
                throw new IllegalArgumentException("A rate limit needs positive attempts and window");
            }
        }
    }
}
