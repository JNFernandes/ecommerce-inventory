package com.ecommerce.inventory.application;

import java.util.Optional;

/**
 * Read model of one catalog product (US-04, US-05): what a client sees. A snapshot of saved stock and
 * list price, read without locks; it carries no domain or persistence type.
 *
 * @param productId product id used in orders, never blank
 * @param name product name, never blank
 * @param availableQuantity units available right now, never negative
 * @param price list price, empty when the product has none yet; never null
 */
public record ProductView(String productId, String name, int availableQuantity, Optional<ProductPrice> price) {

    /**
     * Validates the view.
     *
     * @throws IllegalArgumentException if the id or name is null or blank, the quantity is negative, or
     *     the price is null instead of empty
     */
    public ProductView {
        if (productId == null || productId.isBlank()) {
            throw new IllegalArgumentException("productId must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (availableQuantity < 0) {
            throw new IllegalArgumentException("availableQuantity must not be negative");
        }
        if (price == null) {
            throw new IllegalArgumentException("price must not be null; use Optional.empty()");
        }
    }
}
