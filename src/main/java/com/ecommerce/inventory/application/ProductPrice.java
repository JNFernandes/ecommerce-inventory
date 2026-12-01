package com.ecommerce.inventory.application;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * List price of one catalog product (US-05, ADR 0008): a snapshot for display and for clients to send
 * as the order's unit price. Orders does not check it. The same rules are enforced by the database
 * checks of {@code V6__product_price.sql}; repeating them here makes a broken row fail loudly instead
 * of reaching a client.
 *
 * @param amount greater than 0, at most {@link #MAX_AMOUNT}, at most two decimals; always held with
 *     scale 2 ({@code 229} becomes {@code 229.00})
 * @param currency ISO 4217 code; only {@link #EUR} is allowed
 */
public record ProductPrice(BigDecimal amount, String currency) {

    /** The only currency products are priced in. */
    public static final String EUR = "EUR";

    /** Largest amount a price may have. */
    public static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999.99");

    private static final int DECIMALS = 2;

    /**
     * Validates the price and normalises the amount to two decimals.
     *
     * @throws IllegalArgumentException if the amount is null, not positive, above {@link #MAX_AMOUNT}
     *     or has more than two decimals, or the currency is not {@link #EUR}
     */
    public ProductPrice {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be greater than 0");
        }
        if (amount.compareTo(MAX_AMOUNT) > 0) {
            throw new IllegalArgumentException("amount must not exceed " + MAX_AMOUNT);
        }
        if (amount.stripTrailingZeros().scale() > DECIMALS) {
            throw new IllegalArgumentException("amount must have at most two decimals");
        }
        if (!EUR.equals(currency)) {
            throw new IllegalArgumentException("currency must be " + EUR);
        }
        amount = amount.setScale(DECIMALS, RoundingMode.UNNECESSARY);
    }
}
