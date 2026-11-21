package io.github.cesarurbinah.orderflow.catalog.katas;

/**
 * StockOperation (sealed + pattern-based switch + without default)
 */
public class Kata2 {

    public static void main(String[] args) {
        Stock stock = new Stock(10, 0);
        System.out.println("Stock initial: " + stock.available);

        stock = apply(stock, new Restock(5));
        System.out.println("After Restock(5): " + stock);

        stock = apply(stock, new Reserve(4));
        System.out.println("After Reserve(4): " + stock);

        stock = apply(stock, new Release(2));
        System.out.println("After Release(2): " + stock);

        stock = apply(stock, new WriteOff(6));
        System.out.println("After WriteOff(6): " + stock);

        try {
            apply(stock, new Reserve(100));
        } catch (IllegalStateException ex) {
            System.out.println("Expected error: " + ex.getMessage());
        }

        try {
            new Restock(0);
        } catch (IllegalArgumentException ex) {
            System.out.println("Expected error: " + ex.getMessage());
        }

        try {
            apply(stock, new WriteOff(50));
        } catch (IllegalStateException ex) {
            System.out.println("Expected error: " + ex.getMessage());
        }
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
        int reservedTotal = s.reserved;
        return switch (op) {
            case Reserve(int q) -> {
                if (q > s.available) {
                    throw new IllegalStateException(
                            "Insufficient stock: there are " + s.available + " and are needed " + q);
                }
                reservedTotal = reservedTotal + q;
                yield new Stock(s.available - q, reservedTotal);
            }
            case Release(int q) -> new Stock(s.available + q, reservedTotal - q);
            case Restock(int q) -> new Stock(s.available + q, reservedTotal);
            case WriteOff(int q) -> {
                if (q > s.available) {
                    throw new IllegalStateException(
                            "Can't cancel more than what's available");
                }
                yield new Stock(s.available - q, reservedTotal);
            }
        };
    }
}
