package io.github.cesarurbinah.orderflow.catalog.katas;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Streams
 */
public class Kata3 {

    public static void main(String[] args) {
        System.out.println("\n== Kata 3: Streams ==");
        List<ProductSummary> products = List.of(
                new ProductSummary("Laptop", "Electronics", usd("1200"), 5),
                new ProductSummary("Mouse", "Electronics", usd("25"), 40),
                new ProductSummary("Keyboard", "Electronics", usd("80"), 15),
                new ProductSummary("Chair", "Furniture", usd("150"), 8),
                new ProductSummary("Desk", "Furniture", usd("300"), 3),
                new ProductSummary("Lamp", "Home", usd("30"), 22));

        System.out.println("Stock by category: " + stockByCategory(products));
        System.out.println("Top 3 most expensive: " + top3MostExpensive(products).stream().map(ProductSummary::name).toList());
        System.out.println("Lowest stock: " + lowestStock(products).map(ProductSummary::name).orElse("Empty list"));
        System.out.println("Stock is lower than the empty list: " + lowestStock(List.of()));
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

    record ProductSummary(String name, String category, Money price, int stock) {}

    static Map<String, Integer> stockByCategory(List<ProductSummary> products) {
        return products.stream()
                .collect(Collectors.groupingBy(
                        ProductSummary::category,
                        Collectors.summingInt(ProductSummary::stock)));
    }

    static List<ProductSummary> top3MostExpensive(List<ProductSummary> products) {
        return products.stream()
                .sorted(Comparator.comparing(
                        (ProductSummary p) -> p.price().amount(),
                        Comparator.reverseOrder()))
                .limit(3)
                .toList();
    }

    static Optional<ProductSummary> lowestStock(List<ProductSummary> products) {
        return products.stream()
                .min(Comparator.comparingInt(ProductSummary::stock));
    }

    static Money usd(String amount) {
        return new Money(new BigDecimal(amount), Currency.getInstance("USD"));
    }
}
