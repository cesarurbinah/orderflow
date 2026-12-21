package io.github.cesarurbinah.orderflow.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void normalizesScaleToTheCurrencyFractionDigits() {
        assertThat(Money.of("10", "USD").amount()).isEqualTo(new BigDecimal("10.00"));
        assertThat(Money.of("500", "JPY").amount()).isEqualTo(new BigDecimal("500"));
    }

    @Test
    void plusAddsAmountsOfTheSameCurrency() {
        assertThat(Money.of("10.50", "USD").plus(Money.of("4.25", "USD")))
                .isEqualTo(Money.of("14.75", "USD"));
    }

    @Test
    void plusRejectsDifferentCurrencies() {
        assertThatThrownBy(() -> Money.of("1.00", "USD").plus(Money.of("1.00", "EUR")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Different currencies");
    }

    @Test
    void timesMultipliesByQuantity() {
        assertThat(Money.of("2.50", "USD").times(3)).isEqualTo(Money.of("7.50", "USD"));
    }

    @Test
    void rejectsNegativeAmounts() {
        assertThatThrownBy(() -> Money.of("-0.01", "USD"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMoreDecimalsThanTheCurrencyAllows() {
        assertThatThrownBy(() -> Money.of("10.505", "USD"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("more decimals");
    }
}
