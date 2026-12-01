package com.ecommerce.inventory.support;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/** Arranges and reads {@code stock_items} rows directly with SQL. */
public final class StockFixtures {

    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the fixtures.
     *
     * @param jdbcTemplate JDBC access to the test database
     */
    public StockFixtures(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Inserts a stock row named after its product id, or replaces the quantity of an existing row
     * (its name is kept).
     *
     * @param productId product id
     * @param availableQuantity available quantity
     */
    public void given(String productId, int availableQuantity) {
        jdbcTemplate.update("""
                insert into stock_items (product_id, name, available_quantity, updated_at) values (?, ?, ?, now())
                on conflict (product_id) do update set available_quantity = excluded.available_quantity
                """, productId, productId, availableQuantity);
    }

    /**
     * Inserts or replaces a stock row, name included.
     *
     * @param productId product id
     * @param name product name
     * @param availableQuantity available quantity
     */
    public void given(String productId, String name, int availableQuantity) {
        jdbcTemplate.update("""
                insert into stock_items (product_id, name, available_quantity, updated_at) values (?, ?, ?, now())
                on conflict (product_id)
                do update set name = excluded.name, available_quantity = excluded.available_quantity
                """, productId, name, availableQuantity);
    }

    /**
     * Sets or clears the list price of an existing product (US-05). Both arguments null clears it.
     *
     * @param productId product id
     * @param amount price amount, or null
     * @param currency price currency, or null
     */
    public void givenPrice(String productId, BigDecimal amount, String currency) {
        jdbcTemplate.update(
                "update stock_items set price_amount = ?, price_currency = ? where product_id = ?",
                amount,
                currency,
                productId);
    }

    /**
     * Reads the list price of a product.
     *
     * @param productId product id
     * @return the amount and currency, or empty for an unknown or unpriced product
     */
    public Optional<Map.Entry<BigDecimal, String>> price(String productId) {
        return jdbcTemplate
                .query(
                        "select price_amount, price_currency from stock_items"
                                + " where product_id = ? and price_amount is not null",
                        (row, index) -> Map.entry(row.getBigDecimal("price_amount"), row.getString("price_currency")),
                        productId)
                .stream()
                .findFirst();
    }

    /**
     * Reads the name of a product.
     *
     * @param productId product id
     * @return the name, or empty for an unknown product
     */
    public Optional<String> name(String productId) {
        return jdbcTemplate
                .queryForList("select name from stock_items where product_id = ?", String.class, productId)
                .stream()
                .findFirst();
    }

    /**
     * Reads the available quantity of a product.
     *
     * @param productId product id
     * @return the available quantity, or empty for an unknown product
     */
    public Optional<Integer> available(String productId) {
        return jdbcTemplate
                .queryForList(
                        "select available_quantity from stock_items where product_id = ?", Integer.class, productId)
                .stream()
                .findFirst();
    }
}
