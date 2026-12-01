package com.ecommerce.inventory.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.ecommerce.inventory.support.PostgresTestContainer;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * V6 adds an optional EUR list price to every product and refuses any price a client could not use
 * (US-05 FR-007 to FR-009). Runs Flyway directly on its own database: first up to V5, then V6.
 */
class ProductPriceMigrationIT {

    private static final String PRICED = "SKU-P";

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateWithExistingProducts() {
        PostgreSQLContainer<?> postgres = PostgresTestContainer.instance();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                PostgresTestContainer.isolatedDatabase("product_price_migration"),
                postgres.getUsername(),
                postgres.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("drop schema public cascade; create schema public;");

        flyway(dataSource, "5").migrate();
        jdbc.update("""
                insert into stock_items (product_id, name, available_quantity, updated_at)
                values ('SKU-A', 'Alpha', 3, now()), ('SKU-B', 'Beta', 0, now())
                """);
        flyway(dataSource, "latest").migrate();
    }

    private static Flyway flyway(DriverManagerDataSource dataSource, String target) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    @BeforeEach
    void givenAnUnpricedProduct() {
        jdbc.update("delete from stock_items where product_id = ?", PRICED);
        jdbc.update(
                "insert into stock_items (product_id, name, available_quantity, updated_at) values (?, 'P', 1, now())",
                PRICED);
    }

    @Test
    @DisplayName("should leave every existing product without a price and keep its name and stock")
    void shouldLeaveExistingProductsUnpriced() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select product_id, name, available_quantity, price_amount, price_currency
                from stock_items where product_id in ('SKU-A', 'SKU-B') order by product_id
                """);

        assertThat(rows)
                .extracting(
                        row -> row.get("product_id"),
                        row -> row.get("name"),
                        row -> row.get("available_quantity"),
                        row -> row.get("price_amount"),
                        row -> row.get("price_currency"))
                .containsExactly(tuple("SKU-A", "Alpha", 3, null, null), tuple("SKU-B", "Beta", 0, null, null));
    }

    @ParameterizedTest(name = "{0} EUR")
    @CsvSource({"19.99", "0.01", "229", "229.00", "99999999.99"})
    @DisplayName("should accept a positive EUR price with at most two decimals")
    void shouldAcceptValidPrice(BigDecimal amount) {
        jdbc.update(
                "update stock_items set price_amount = ?, price_currency = 'EUR' where product_id = ?", amount, PRICED);

        assertThat(jdbc.queryForObject(
                        "select price_amount from stock_items where product_id = ?", BigDecimal.class, PRICED))
                .isEqualByComparingTo(amount);
    }

    @ParameterizedTest(name = "{0} {1} → {2}")
    @CsvSource(
            nullValues = "NULL",
            value = {
                "0, EUR, ck_stock_items_price_positive",
                "-1, EUR, ck_stock_items_price_positive",
                "100000000.00, EUR, ck_stock_items_price_positive",
                "19.999, EUR, ck_stock_items_price_two_decimals",
                "19.99, USD, ck_stock_items_price_currency",
                "19.99, eur, ck_stock_items_price_currency",
                "19.99, NULL, ck_stock_items_price_pair",
                "NULL, EUR, ck_stock_items_price_pair"
            })
    @DisplayName("should refuse a price a client could not use and keep the product unpriced")
    void shouldRefuseInvalidPrice(BigDecimal amount, String currency, String constraint) {
        assertThatThrownBy(() -> jdbc.update(
                        "update stock_items set price_amount = ?, price_currency = ? where product_id = ?",
                        amount,
                        currency,
                        PRICED))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);

        assertThat(jdbc.queryForMap(
                        "select price_amount, price_currency from stock_items where product_id = ?", PRICED))
                .containsEntry("price_amount", null)
                .containsEntry("price_currency", null);
    }
}
