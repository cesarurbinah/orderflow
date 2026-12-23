package io.github.cesarurbinah.orderflow.security;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import io.github.cesarurbinah.orderflow.common.error.ServiceUnavailableException;

/**
 * Contador de ventana fija en Redis, compartido por todas las instancias de la API.
 * El script Lua se ejecuta de forma atómica: peticiones simultáneas no pueden saltarse el límite.
 */
@Component
class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    /** Devuelve 0 si el intento se admite; si no, los milisegundos que faltan para que termine la ventana. */
    private static final RedisScript<Long> TRY_ACQUIRE = RedisScript.of("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            if count <= tonumber(ARGV[2]) then
                return 0
            end
            local ttl = redis.call('PTTL', KEYS[1])
            if ttl < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
                ttl = tonumber(ARGV[1])
            end
            return math.max(ttl, 1)
            """, Long.class);

    private final StringRedisTemplate redis;

    RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Cuenta un intento. Si el límite ya se superó, devuelve cuánto hay que esperar. */
    Optional<Duration> tryAcquire(String key, RateLimitProperties.Rule rule) {
        try {
            Long waitMillis = redis.execute(TRY_ACQUIRE, List.of(key),
                    Long.toString(rule.window().toMillis()), Integer.toString(rule.attempts()));
            return waitMillis == 0 ? Optional.empty() : Optional.of(Duration.ofMillis(waitMillis));
        } catch (DataAccessException e) {
            // Sin Redis no se puede limitar: se rechaza en vez de dejar la puerta abierta.
            throw new ServiceUnavailableException("Authentication is temporarily unavailable", e);
        }
    }

    void reset(String key) {
        try {
            redis.delete(key);
        } catch (DataAccessException e) {
            log.warn("Could not reset a rate limit counter; it will expire on its own", e);
        }
    }
}
