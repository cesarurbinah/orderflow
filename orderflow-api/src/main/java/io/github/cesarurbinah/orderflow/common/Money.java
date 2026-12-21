package io.github.cesarurbinah.orderflow.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/**
 * Monto monetario inmutable. Normaliza la escala según la moneda (USD = 2 decimales, JPY = 0)
 * y rechaza montos negativos o con más decimales de los que la moneda admite.
 */
public record Money(BigDecimal amount, Currency currency) {

    public Money {
        Objects.requireNonNull(amount, "amount cannot be null");
        Objects.requireNonNull(currency, "currency cannot be null");
        int digits = currency.getDefaultFractionDigits();
        if (digits < 0) {
            throw new IllegalArgumentException("Unsupported currency: " + currency.getCurrencyCode());
        }
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("The amount cannot be negative: " + amount.toPlainString());
        }
        try {
            amount = amount.setScale(digits, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Amount " + amount.toPlainString()
                    + " has more decimals than " + currency.getCurrencyCode() + " allows", e);
        }
    }

    public static Money of(String amount, String currencyCode) {
        return new Money(new BigDecimal(amount), Currency.getInstance(currencyCode));
    }

    public Money plus(Money other) {
        Objects.requireNonNull(other, "other cannot be null");
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);
    }

    public Money times(int quantity) {
        return new Money(amount.multiply(BigDecimal.valueOf(quantity)), currency);
    }

    private void requireSameCurrency(Money other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("Different currencies: " + currency.getCurrencyCode()
                    + " vs " + other.currency.getCurrencyCode());
        }
    }
}
