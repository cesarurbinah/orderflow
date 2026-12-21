package io.github.cesarurbinah.orderflow.catalog;

import java.math.BigDecimal;

import io.github.cesarurbinah.orderflow.common.Money;

public record PriceResponse(BigDecimal amount, String currency) {

    public static PriceResponse from(Money money) {
        return new PriceResponse(money.amount(), money.currency().getCurrencyCode());
    }
}
