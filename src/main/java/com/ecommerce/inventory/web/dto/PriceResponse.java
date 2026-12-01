package com.ecommerce.inventory.web.dto;

import com.ecommerce.inventory.application.ProductPrice;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * A product's list price as returned over HTTP (US-05, ADR 0008).
 *
 * @param amount amount with two decimals, greater than 0
 * @param currency ISO 4217 currency code
 */
@Schema(
        description = "List price: a snapshot for display and for the order's unitPrice. Orders does not"
                + " check it against this value.")
public record PriceResponse(
        @Schema(
                description = "Amount with two decimals, greater than 0 and at most 99999999.99.",
                minimum = "0",
                exclusiveMinimum = true,
                maximum = "99999999.99",
                example = "19.99")
        BigDecimal amount,

        @Schema(
                description = "ISO 4217 currency code. Every product is priced in EUR today; read it rather"
                        + " than assume it.",
                allowableValues = {ProductPrice.EUR},
                example = "EUR")
        String currency) {

    /**
     * Maps the application price to the response.
     *
     * @param price the list price
     * @return the response record
     */
    public static PriceResponse from(ProductPrice price) {
        return new PriceResponse(price.amount(), price.currency());
    }
}
