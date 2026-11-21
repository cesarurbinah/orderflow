package io.github.cesarurbinah.orderflow.catalog.katas;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/**
 * KATA 1: Money
 */
public class Kata1 {

    public static void main(String[] args) {
        System.out.println(new Money(new BigDecimal("10.50"), Currency.getInstance("USD"))
                .plus(new Money(new BigDecimal("4.25"), Currency.getInstance("USD"))));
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

        static Money of(String amount, String currencyCode) {
            return new Money(new BigDecimal(amount), Currency.getInstance(currencyCode));
        }

        Money plus(Money other) {
            Objects.requireNonNull(other, "other cannot be null");
            if (!currency.equals(other.currency)) {
                throw new IllegalArgumentException(
                        "Different currencies: " + currency.getCurrencyCode()
                                + " vs " + other.currency.getCurrencyCode());
            }
            return new Money(amount.add(other.amount), currency);
        }
    }
}
