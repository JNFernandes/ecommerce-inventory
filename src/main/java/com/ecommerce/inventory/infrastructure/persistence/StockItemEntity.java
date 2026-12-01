package com.ecommerce.inventory.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

/** Persistence model of {@code stock_items}. Never leaves this package. */
@Entity
@Table(name = "stock_items")
class StockItemEntity {

    @Id
    @Column(name = "product_id", length = 64)
    private String productId;

    /** Catalog name. Written only by migrations and the local seed; this class never changes it. */
    @Column(name = "name", nullable = false, length = 200, updatable = false)
    private String name;

    @Column(name = "available_quantity", nullable = false)
    private int availableQuantity;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * List price amount, null for an unpriced product (US-05). Written only by migrations, the local
     * seed and manual SQL; {@code updatable = false} keeps reservations from ever writing it.
     */
    @Column(name = "price_amount", updatable = false)
    private BigDecimal priceAmount;

    /** List price currency, null exactly when {@link #priceAmount} is null. Read-only, like the amount. */
    @Column(name = "price_currency", length = 3, updatable = false)
    private String priceCurrency;

    protected StockItemEntity() {}

    String getProductId() {
        return productId;
    }

    String getName() {
        return name;
    }

    Optional<BigDecimal> getPriceAmount() {
        return Optional.ofNullable(priceAmount);
    }

    Optional<String> getPriceCurrency() {
        return Optional.ofNullable(priceCurrency);
    }

    int getAvailableQuantity() {
        return availableQuantity;
    }

    void updateAvailableQuantity(int quantity, Instant at) {
        this.availableQuantity = quantity;
        this.updatedAt = at;
    }
}
