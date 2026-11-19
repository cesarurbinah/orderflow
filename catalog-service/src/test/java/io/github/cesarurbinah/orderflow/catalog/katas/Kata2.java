package io.github.cesarurbinah.orderflow.catalog.katas;

/**
 * StockOperation (sealed + pattern-based switch + without default)
 */
public class Kata2 {

    public static void main(String[] args) {
        int stock = 10;
        System.out.println("Stock initial: " + stock);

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

    static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive: " + quantity);
        }
    }

    static int apply(int currentStock, StockOperation op) {
        return switch (op) {
            case Reserve(int q) -> {
                if (q > currentStock) {
                    throw new IllegalStateException(
                            "Insufficient stock: there are " + currentStock + " and are needed " + q);
                }
                yield currentStock - q;
            }
            case Release(int q) -> currentStock + q;
            case Restock(int q) -> currentStock + q;
            case WriteOff(int q) -> {
                if (q > currentStock) {
                    throw new IllegalStateException(
                            "Can't cancel more than what's available");
                }
                yield currentStock - q;
            }
        };
    }
}
