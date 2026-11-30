package io.github.cesarurbinah.orderflow.catalog.katas;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

public class ClockBeanTest {
    
    @Test 
    void shouldReturnFixedTime() {
        Instant fixedInstant = Instant.parse("2026-01-15T10:00:00Z");

        Clock fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC);

        Instant result = Instant.now(fixedClock);

        assertEquals(fixedInstant, result);
    }
}
