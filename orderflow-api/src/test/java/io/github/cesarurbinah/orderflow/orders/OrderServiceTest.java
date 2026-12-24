package io.github.cesarurbinah.orderflow.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class OrderServiceTest {

    @Test
    void onlyOrdersThatReallyExpiredAreCounted() {
        OrderTransactions transactions = mock(OrderTransactions.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        OrderService service = new OrderService(transactions, registry);
        when(transactions.expire(1L)).thenReturn(true);
        when(transactions.expire(2L)).thenReturn(false);

        service.expire(1L);
        service.expire(2L);

        assertThat(registry.get("orderflow.orders").tag("type", "expired").counter().count()).isEqualTo(1);
    }
}
