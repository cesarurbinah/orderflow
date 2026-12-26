package io.github.cesarurbinah.orderflow.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.github.cesarurbinah.orderflow.common.error.TooManyRequestsException;

class AuthThrottleTest {

    private final RateLimitProperties.Rule perAccount = new RateLimitProperties.Rule(5, Duration.ofMinutes(15));
    private final RateLimitProperties.Rule perIp = new RateLimitProperties.Rule(30, Duration.ofMinutes(15));
    private final RateLimitProperties.Rule perRegistration = new RateLimitProperties.Rule(5, Duration.ofHours(1));
    private final RateLimiter limiter = mock(RateLimiter.class);
    private final AuthThrottle throttle = new AuthThrottle(limiter,
            new RateLimitProperties(perAccount, perIp, perRegistration, perRegistration, perRegistration));

    @Test
    void aBlockedIpDoesNotConsumeTheAccountCounter() {
        when(limiter.tryAcquire("rate:login:ip:203.0.113.7", perIp))
                .thenReturn(Optional.of(Duration.ofSeconds(30)));

        assertThatThrownBy(() -> throttle.checkLogin("203.0.113.7", "ana@test.local"))
                .isInstanceOf(TooManyRequestsException.class);

        verify(limiter, never()).tryAcquire(any(), eq(perAccount));
    }

    @Test
    void theAccountKeyDoesNotExposeTheEmail() {
        when(limiter.tryAcquire(any(), any())).thenReturn(Optional.empty());

        throttle.checkLogin("203.0.113.7", "ana@test.local");

        verify(limiter).tryAcquire(argThat(key -> key.startsWith("rate:login:account:") && !key.contains("ana")),
                eq(perAccount));
    }
}
