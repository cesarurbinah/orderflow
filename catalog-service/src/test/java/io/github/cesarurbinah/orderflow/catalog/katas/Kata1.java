package io.github.cesarurbinah.orderflow.catalog.katas;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * KATA 1: Money
 */
public class Kata1 {

    public static void main(String[] args) {
        System.out.println(new Money(new BigDecimal("10.50"), "USD")
                .plus(new Money(new BigDecimal("4.25"), "USD")));
    }

    record Money(BigDecimal amount, String currency) {
        Money {
            Objects.requireNonNull(amount, "amount cannot be null");
            Objects.requireNonNull(currency, "currency cannot be null");
            if (amount.signum() < 0) {
                throw new IllegalArgumentException("amount cannot be negative: " + amount);
            }
            if (currency.isBlank()) {
                throw new IllegalArgumentException("currency cannot be empty");
            }
        }

        Money plus(Money other) {
            Objects.requireNonNull(other, "other cannot be null");
            if (!currency.equals(other.currency)) {
                throw new IllegalArgumentException(
                        "Different currencies: " + currency + " vs " + other.currency);
            }
            return new Money(amount.add(other.amount), currency);
        }
    }
}
