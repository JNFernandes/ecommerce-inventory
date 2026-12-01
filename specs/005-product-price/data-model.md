# Data Model: Product Price in the Read-Only Catalog (US-05)

## 1. Table `stock_items` (V6)

| Column | Type | Null | Rule |
|---|---|---|---|
| `product_id` | `varchar(64)` | no | unchanged (PK) |
| `name` | `varchar(200)` | no | unchanged (US-04) |
| `available_quantity` | `integer` | no | unchanged, `>= 0` |
| `updated_at` | `timestamptz` | no | unchanged |
| `price_amount` | `numeric` | yes | `> 0`, `<= 99999999.99`, at most two decimals (`= trunc(x, 2)`) |
| `price_currency` | `varchar(3)` | yes | `= 'EUR'` |

Pair rule: both price columns are null, or both are set (`ck_stock_items_price_pair`). Existing rows
get `null`/`null`. Written only by migrations, the local seed and manual SQL; the application never
writes them (entity fields are `updatable = false`, and the app never inserts stock rows).

```sql
-- V6__product_price.sql
alter table stock_items add column price_amount numeric;
alter table stock_items add column price_currency varchar(3);
alter table stock_items add constraint ck_stock_items_price_pair
    check ((price_amount is null) = (price_currency is null));
alter table stock_items add constraint ck_stock_items_price_positive
    check (price_amount > 0 and price_amount <= 99999999.99);
alter table stock_items add constraint ck_stock_items_price_two_decimals
    check (price_amount = trunc(price_amount, 2));
alter table stock_items add constraint ck_stock_items_price_currency
    check (price_currency = 'EUR');
```

A `CHECK` whose expression is `null` passes, so the three value checks accept unpriced rows; the
pair check rejects half a price.

## 2. Persistence (`infrastructure.persistence`)

`StockItemEntity` gains, read-only:

```java
@Column(name = "price_amount", updatable = false) private BigDecimal priceAmount;   // nullable
@Column(name = "price_currency", length = 3, updatable = false) private String priceCurrency; // nullable
Optional<BigDecimal> getPriceAmount(); Optional<String> getPriceCurrency();  // package-private
```

`ProductCatalogReaderAdapter.toView` builds `Optional<ProductPrice>` when both are present.
`StockItemMapper` (reservation flow) is unchanged.

## 3. Application read model (`application`)

```java
/** A product's list price, normalised to two decimals. */
public record ProductPrice(BigDecimal amount, String currency) {
    public static final String EUR = "EUR";
    public static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999.99");
    // amount: not null, > 0, <= MAX_AMOUNT, stripTrailingZeros().scale() <= 2; stored with scale 2
    // currency: equals EUR
}

public record ProductView(String productId, String name, int availableQuantity,
                          Optional<ProductPrice> price) { // price: never null
}
```

`IllegalArgumentException` for any broken invariant, as `ProductView` already does.

## 4. Web (`web.dto`)

```java
public record PriceResponse(BigDecimal amount, String currency) {
    static PriceResponse from(ProductPrice price);
}
public record ProductResponse(String id, String name, int availableQuantity,
                              Optional<PriceResponse> price) // serialised as object or null
```

`ProductPageResponse` is unchanged (it maps items through `ProductResponse.from`).

## 5. Local seed (`db/local/R__seed_local_stock.sql`)

| Product | Name | Price (EUR) | Quantity (first seed) |
|---|---|---|---|
| SKU-001 | Wireless Mouse | 24.99 | 10 |
| SKU-002 | Mechanical Keyboard | 89.90 | 25 |
| SKU-003 | USB-C Hub | 19.99 | 100 |
| SKU-004 | 27-inch Monitor | 229.00 | 5 |
| SKU-005 | Webcam HD | 49.50 | 0 |

`on conflict (product_id) do update set name, price_amount, price_currency` (never the quantity).
