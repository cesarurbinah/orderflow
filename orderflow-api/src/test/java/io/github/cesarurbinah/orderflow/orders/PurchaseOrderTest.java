package io.github.cesarurbinah.orderflow.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Currency;

import org.junit.jupiter.api.Test;

import io.github.cesarurbinah.orderflow.common.Money;
import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.common.error.InvalidRequestException;

class PurchaseOrderTest {

    static final Instant T0 = Instant.parse("2026-01-15T10:00:00Z");
    static final Instant T1 = Instant.parse("2026-01-15T10:10:00Z");
    static final Instant DEADLINE = Instant.parse("2026-01-15T10:30:00Z");

    PurchaseOrder order = new PurchaseOrder(1L, Currency.getInstance("USD"), T0, DEADLINE);

    @Test
    void newOrderIsPendingWithZeroTotal() {
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.total()).isEqualTo(Money.of("0", "USD"));
    }

    @Test
    void totalAddsUpEveryLine() {
        order.addLine(1L, "A", "Product A", 3, Money.of("10.00", "USD"));
        order.addLine(2L, "B", "Product B", 2, Money.of("2.50", "USD"));

        assertThat(order.total()).isEqualTo(Money.of("35.00", "USD"));
        assertThat(order.getLines()).hasSize(2);
    }

    @Test
    void rejectsLinesInAnotherCurrency() {
        assertThatThrownBy(() -> order.addLine(1L, "A", "Product A", 1, Money.of("1.00", "EUR")))
                .isInstanceOf(InvalidRequestException.class);
        assertThat(order.getLines()).isEmpty();
    }

    @Test
    void pendingOrdersCanBeConfirmed() {
        order.confirm(T1);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getUpdatedAt()).isEqualTo(T1);
    }

    @Test
    void pendingOrdersCanBeCancelled() {
        order.cancel(T1);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void confirmedOrdersCannotBeCancelled() {
        order.confirm(T1);

        assertThatThrownBy(() -> order.cancel(T1)).isInstanceOf(ConflictException.class);
    }

    @Test
    void cancelledOrdersCannotBeConfirmed() {
        order.cancel(T1);

        assertThatThrownBy(() -> order.confirm(T1)).isInstanceOf(ConflictException.class);
    }

    @Test
    void ordersCannotBeConfirmedOnceTheDeadlineIsReached() {
        assertThatThrownBy(() -> order.confirm(DEADLINE)).isInstanceOf(ConflictException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void ordersCannotExpireBeforeTheDeadline() {
        assertThatThrownBy(() -> order.expire(T1)).isInstanceOf(ConflictException.class);
        assertThat(order.isDue(T1)).isFalse();
    }

    @Test
    void dueOrdersExpireAndStayClosed() {
        order.expire(DEADLINE);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.EXPIRED);
        assertThatThrownBy(() -> order.cancel(DEADLINE)).isInstanceOf(ConflictException.class);
    }
}
