package io.github.cesarurbinah.orderflow.katas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * StockOperation (sealed + pattern-based switch + without default)
 */
public class Kata2Test {

    Stock stock = new Stock(10, 0);

    @Test
    void reservingMovesUnitsFromAvailableToReserved() {
        assertThat(apply(stock, new Reserve(4))).isEqualTo(new Stock(6, 4));
    }

    @Test
    void reservingMoreThanAvailableFails() {
        assertThatThrownBy(() -> apply(stock, new Reserve(20)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void releasingReturnsUnitsToAvailable() {
        assertThat(apply(new Stock(6, 4), new Release(3))).isEqualTo(new Stock(9, 1));
    }

    @Test
    void releasingMoreThanReservedFails() {
        assertThatThrownBy(() -> apply(new Stock(6, 4), new Release(5)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void restockingIncreasesAvailable() {
        assertThat(apply(stock, new Restock(5))).isEqualTo(new Stock(15, 0));
    }

    @Test
    void writingOffMoreThanAvailableFails() {
        assertThatThrownBy(() -> apply(stock, new WriteOff(11)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void nonPositiveQuantityIsRejected() {
        assertThatThrownBy(() -> new Restock(0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    sealed interface StockOperation permits Reserve, Release, Restock, WriteOff {}

    record Reserve(int quantity) implements StockOperation {
        Reserve { requirePositive(quantity); }
    }

    record Release(int quantity) implements StockOperation {
        Release { requirePositive(quantity); }
    }

    record Restock(int quantity) implements StockOperation {
        Restock { requirePositive(quantity); }
    }

    record WriteOff(int quantity) implements StockOperation {
        WriteOff { requirePositive(quantity); }
    }

    record Stock(int available, int reserved) {}

    static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive: " + quantity);
        }
    }

    static Stock apply(Stock s, StockOperation op) {
        return switch (op) {
            case Reserve(int q) -> {
                if (q > s.available()) {
                    throw new IllegalStateException(
                            "Insufficient stock: there are " + s.available() + " and " + q + " are needed");
                }
                yield new Stock(s.available() - q, s.reserved() + q);
            }
            case Release(int q) -> {
                if (q > s.reserved()) {
                    throw new IllegalStateException("Cannot release more than what is reserved");
                }
                yield new Stock(s.available() + q, s.reserved() - q);
            }
            case Restock(int q) -> new Stock(s.available() + q, s.reserved());
            case WriteOff(int q) -> {
                if (q > s.available()) {
                    throw new IllegalStateException("Cannot write off more than what is available");
                }
                yield new Stock(s.available() - q, s.reserved());
            }
        };
    }
}
