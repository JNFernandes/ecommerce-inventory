package com.ecommerce.inventory.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.ecommerce.inventory.support.AbstractPostgresIT;
import com.ecommerce.inventory.support.StockFixtures;
import java.math.BigDecimal;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;

/**
 * The local profile seeds the sample products once and never resets them (FR-026, spec Story 6); it
 * names and prices them and keeps existing quantities (US-04 FR-019, US-05 FR-011).
 */
@ActiveProfiles("local")
class LocalSeedIT extends AbstractPostgresIT {

    private static final Map<String, Integer> SAMPLE =
            Map.of("SKU-001", 10, "SKU-002", 25, "SKU-003", 100, "SKU-004", 5, "SKU-005", 0);

    private static final Map<String, String> NAMES = Map.of(
            "SKU-001", "Wireless Mouse",
            "SKU-002", "Mechanical Keyboard",
            "SKU-003", "USB-C Hub",
            "SKU-004", "27-inch Monitor",
            "SKU-005", "Webcam HD");

    private static final Map<String, String> PRICES = Map.of(
            "SKU-001", "24.99",
            "SKU-002", "89.90",
            "SKU-003", "19.99",
            "SKU-004", "229.00",
            "SKU-005", "49.50");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("should apply the local seed through Flyway when the local profile is active")
    void shouldApplySeedWithLocalProfile() {
        assertThat(flyway.getConfiguration().getLocations())
                .extracting(Object::toString)
                .contains("classpath:db/local");
        assertThat(jdbc.queryForObject(
                        "select count(*) from flyway_schema_history"
                                + " where script = 'R__seed_local_stock.sql' and success",
                        Integer.class))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("should create the five documented sample products and never reset or duplicate them")
    void shouldSeedWithoutResetting() {
        StockFixtures stock = new StockFixtures(jdbc);
        jdbc.execute("truncate table stock_items cascade");

        runSeed();
        SAMPLE.forEach(
                (productId, quantity) -> assertThat(stock.available(productId)).contains(quantity));

        stock.given("SKU-003", 42);
        runSeed();
        assertThat(stock.available("SKU-003")).contains(42);
        assertThat(jdbc.queryForObject("select count(*) from stock_items", Integer.class))
                .isEqualTo(5);
    }

    @Test
    @DisplayName("should give the five sample products their names")
    void shouldNameSampleProducts() {
        StockFixtures stock = new StockFixtures(jdbc);
        jdbc.execute("truncate table stock_items cascade");

        runSeed();

        NAMES.forEach((productId, name) -> assertThat(stock.name(productId)).contains(name));
    }

    @Test
    @DisplayName("should name an existing sample product without changing its stock")
    void shouldNameExistingProductWithoutResettingStock() {
        StockFixtures stock = new StockFixtures(jdbc);
        jdbc.execute("truncate table stock_items cascade");
        stock.given("SKU-003", "SKU-003", 7);

        runSeed();

        assertThat(stock.name("SKU-003")).contains("USB-C Hub");
        assertThat(stock.available("SKU-003")).contains(7);
    }

    @Test
    @DisplayName("should give the five sample products their EUR list prices")
    void shouldPriceSampleProducts() {
        StockFixtures stock = new StockFixtures(jdbc);
        jdbc.execute("truncate table stock_items cascade");

        runSeed();

        PRICES.forEach((productId, amount) ->
                assertThat(stock.price(productId)).contains(Map.entry(new BigDecimal(amount), "EUR")));
    }

    @Test
    @DisplayName("should price an existing unpriced sample product without changing its stock")
    void shouldPriceExistingProductWithoutResettingStock() {
        StockFixtures stock = new StockFixtures(jdbc);
        jdbc.execute("truncate table stock_items cascade");
        stock.given("SKU-004", "SKU-004", 2);

        runSeed();

        assertThat(stock.price("SKU-004")).contains(Map.entry(new BigDecimal("229.00"), "EUR"));
        assertThat(stock.available("SKU-004")).contains(2);
    }

    private void runSeed() {
        new ResourceDatabasePopulator(new ClassPathResource("db/local/R__seed_local_stock.sql")).execute(dataSource);
    }
}
