package io.github.cesarurbinah.orderflow.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import io.github.cesarurbinah.orderflow.common.error.ServiceUnavailableException;

class RateLimiterTest {

    @Test
    void attemptsAreRejectedWhenRedisIsDown() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("down"));
        var rule = new RateLimitProperties.Rule(5, Duration.ofMinutes(1));

        assertThatThrownBy(() -> new RateLimiter(redis).tryAcquire("key", rule))
                .isInstanceOf(ServiceUnavailableException.class);
    }
}
