package io.github.cesarurbinah.orderflow.catalog.katas;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Optional
 */
public class Kata4 {

    public static void main(String[] args) {
        System.out.println("\n== Kata 4: Optional ==");
        List<Product> catalog = List.of(
                new Product("SKU-001", "Laptop", usd("1200"), 5),
                new Product("SKU-002", "Mouse", usd("25"), 40));

        Product found = findBySku(catalog, "SKU-001")
                .orElseThrow(() -> new ProductNotFoundException("SKU-001"));
        System.out.println("orElseThrow -> " + found);
        try {
            findBySku(catalog, "SKU-999").orElseThrow(() -> new ProductNotFoundException(("SKU-999")));
        } catch (ProductNotFoundException ex) {
            System.out.println("orElseThrow -> " + ex.getMessage());
        }

        Optional<String> name = findBySku(catalog, "SKU-002").map(Product::name);
        System.out.println("map -> " + name);
        System.out.println("map (no exists) -> " + findBySku(catalog, "SKU-999").map(Product::name));

        findBySku(catalog, "SKU-001").ifPresentOrElse(
                p -> System.out.println("ifPresentOrElse -> found: " + p.name()),
                () -> System.out.println("ifPresentOrElse -> not found"));
        findBySku(catalog, "SKU-999").ifPresentOrElse(
                p -> System.out.println("ifPresentOrElse -> found: " + p.name()),
                () -> System.out.println("ifPresentOrElse -> not found"));
    }

    record Money(BigDecimal amount, Currency currency) {
        Money {
            Objects.requireNonNull(amount, "amount cannot be null");
            Objects.requireNonNull(currency, "currency cannot be null");
            if (amount.signum() < 0) {
                throw new IllegalArgumentException("The amount cannot be negative: " + amount);
            }
            amount = amount.setScale(currency.getDefaultFractionDigits(), RoundingMode.UNNECESSARY);
        }
    }

    record Product(String sku, String name, Money price, int stock) {}

    static class ProductNotFoundException extends RuntimeException {
        ProductNotFoundException(String sku) {
            super("There's not product with SKU: " + sku);
        }
    }

    static Optional<Product> findBySku(List<Product> products, String sku) {
        return products.stream()
                .filter(p -> p.sku().equalsIgnoreCase(sku))
                .findFirst();
    }

    static Money usd(String amount) {
        return new Money(new BigDecimal(amount), Currency.getInstance("USD"));
    }
}
