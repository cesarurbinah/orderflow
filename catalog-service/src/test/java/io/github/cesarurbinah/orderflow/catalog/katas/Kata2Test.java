package io.github.cesarurbinah.orderflow.catalog.katas;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * StockOperation (sealed + pattern-based switch + without default)
 */
public class Kata2Test {

    Stock stock = new Stock(10, 0);

    @Test
    void reservingMoreThanAvailableFails() {
        assertThatThrownBy(() -> apply(stock, new Reserve(20)))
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

    static void apply(Stock s, StockOperation op) {
        int reservedTotal = s.reserved;
        switch (op) {
            case Reserve(int q) -> {
                if (q > s.available) {
                    throw new IllegalStateException(
                            "Insufficient stock: there are " + s.available + " and are needed " + q);
                }
                reservedTotal = reservedTotal + q;
                new Stock(s.available - q, reservedTotal);
            }
            case Release(int q) -> new Stock(s.available + q, reservedTotal - q);
            case Restock(int q) -> new Stock(s.available + q, reservedTotal);
            case WriteOff(int q) -> {
                if (q > s.available) {
                    throw new IllegalStateException(
                            "Can't cancel more than what's available");
                }
                new Stock(s.available - q, reservedTotal);
            }
        }
    }
}
