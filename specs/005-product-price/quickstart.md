# Quickstart: Product Price in the Read-Only Catalog (US-05)

Manual validation against ecommerce-infra. Prerequisites as in the README (Docker, JDK 21,
`docker compose up -d` in `ecommerce-infra`).

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot'
.\mvnw.cmd spring-boot:run      # local profile: V6 + the repeatable seed
```

1. **Sample prices**: `curl -s http://localhost:8081/products` lists SKU-001..005 with
   `price` 24.99, 89.90, 19.99, 229.00, 49.50, all `EUR`; quantities are whatever the local
   database held before (not reset).
2. **One product**: `curl -s http://localhost:8081/products/SKU-003` →
   `{"id":"SKU-003","name":"USB-C Hub","availableQuantity":…,"price":{"amount":19.99,"currency":"EUR"}}`.
3. **Unpriced product**: in psql
   (`docker exec -it <postgres> psql -U inventory_user inventory`):
   `insert into stock_items (product_id, name, available_quantity, updated_at) values ('SKU-900', 'Test', 1, now());`
   then `GET /products/SKU-900` shows `"price":null` and the list still answers `200`.
4. **Invalid prices refused**: each of these fails with a check violation and changes nothing:
   `update stock_items set price_amount = 0, price_currency = 'EUR' where product_id = 'SKU-900';`
   `… price_amount = 19.999 …`, `… price_currency = 'USD' …`,
   `update stock_items set price_amount = 5 where product_id = 'SKU-900';` (no currency).
5. **Reservation keeps the price**: place an order for SKU-003 through Orders (or produce
   `orders.order-placed` with kafka-ui); `availableQuantity` drops and `price` stays 19.99.
6. **Docs**: `http://localhost:8081/swagger-ui.html` shows `price` (nullable) with `amount` and
   `currency`.
7. Clean up: `delete from stock_items where product_id = 'SKU-900';`
