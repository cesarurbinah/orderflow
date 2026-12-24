package io.github.cesarurbinah.orderflow.orders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;

class OrderExpirationJobTest {

    @Test
    void oneFailingOrderDoesNotStopTheRest() {
        PurchaseOrderRepository orders = mock(PurchaseOrderRepository.class);
        OrderService service = mock(OrderService.class);
        Clock clock = Clock.fixed(Instant.parse("2026-01-15T10:00:00Z"), ZoneOffset.UTC);
        when(orders.findDueIds(any(), any())).thenReturn(List.of(1L, 2L));
        when(service.expire(1L)).thenThrow(new IllegalStateException("boom"));
        when(service.expire(2L)).thenReturn(true);

        new OrderExpirationJob(orders, service, clock).expireDueOrders();

        verify(service).expire(2L);
    }
}
