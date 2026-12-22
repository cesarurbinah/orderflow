package io.github.cesarurbinah.orderflow.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import io.github.cesarurbinah.orderflow.common.error.ConflictException;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Dispatch;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Release;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Reserve;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.Restock;
import io.github.cesarurbinah.orderflow.inventory.StockOperation.WriteOff;

class StockTest {

    static final Instant T0 = Instant.parse("2026-01-15T10:00:00Z");
    static final Instant T1 = Instant.parse("2026-01-15T11:00:00Z");

    Stock stock = new Stock(1L, T0);

    private Stock stockWith(int available, int reserved) {
        Stock s = new Stock(1L, T0);
        if (available + reserved > 0) {
            s.apply(new Restock(available + reserved), T0);
        }
        if (reserved > 0) {
            s.apply(new Reserve(reserved), T0);
        }
        return s;
    }

    @Test
    void newStockIsEmpty() {
        assertThat(stock.getAvailable()).isZero();
        assertThat(stock.getReserved()).isZero();
    }

    @Test
    void restockIncreasesAvailableAndTouchesTheTimestamp() {
        stock.apply(new Restock(10), T1);

        assertThat(stock.getAvailable()).isEqualTo(10);
        assertThat(stock.getReserved()).isZero();
        assertThat(stock.getUpdatedAt()).isEqualTo(T1);
    }

    @Test
    void reserveMovesUnitsFromAvailableToReserved() {
        Stock s = stockWith(10, 0);

        s.apply(new Reserve(4), T1);

        assertThat(s.getAvailable()).isEqualTo(6);
        assertThat(s.getReserved()).isEqualTo(4);
    }

    @Test
    void reserveMoreThanAvailableFailsAndLeavesStockUntouched() {
        Stock s = stockWith(3, 0);

        assertThatThrownBy(() -> s.apply(new Reserve(4), T1))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Insufficient stock");
        assertThat(s.getAvailable()).isEqualTo(3);
        assertThat(s.getReserved()).isZero();
        assertThat(s.getUpdatedAt()).isEqualTo(T0);
    }

    @Test
    void releaseReturnsReservedUnitsToAvailable() {
        Stock s = stockWith(6, 4);

        s.apply(new Release(3), T1);

        assertThat(s.getAvailable()).isEqualTo(9);
        assertThat(s.getReserved()).isEqualTo(1);
    }

    @Test
    void releaseMoreThanReservedFails() {
        Stock s = stockWith(6, 4);

        assertThatThrownBy(() -> s.apply(new Release(5), T1))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void writeOffRemovesAvailableUnitsOnly() {
        Stock s = stockWith(6, 4);

        s.apply(new WriteOff(6), T1);

        assertThat(s.getAvailable()).isZero();
        assertThat(s.getReserved()).isEqualTo(4);
        assertThatThrownBy(() -> s.apply(new WriteOff(1), T1))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void dispatchRemovesReservedUnitsForGood() {
        Stock s = stockWith(6, 4);

        s.apply(new Dispatch(3), T1);

        assertThat(s.getAvailable()).isEqualTo(6);
        assertThat(s.getReserved()).isEqualTo(1);
        assertThatThrownBy(() -> s.apply(new Dispatch(2), T1))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void restockBeyondTheUnitLimitFails() {
        assertThatThrownBy(() -> stock.apply(new Restock(Stock.MAX_UNITS + 1), T1))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void operationsRejectNonPositiveQuantities() {
        assertThatThrownBy(() -> new Reserve(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Release(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Restock(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WriteOff(-5)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reserveFollowedByReleaseRestoresTheOriginalStock() {
        Stock s = stockWith(10, 0);

        s.apply(new Reserve(7), T1);
        s.apply(new Release(7), T1);

        assertThat(s.getAvailable()).isEqualTo(10);
        assertThat(s.getReserved()).isZero();
    }
}
