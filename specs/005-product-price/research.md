# Research: Product Price in the Read-Only Catalog (US-05)

Decisions taken while planning. Each one says what was chosen, why, and what else was considered.

## R1. Storage: two nullable columns on `stock_items`, unconstrained `numeric`

**Decision**: `V6__product_price.sql` adds `price_amount numeric` and `price_currency varchar(3)`,
both nullable, with four named checks:

| Constraint | Rule |
|---|---|
| `ck_stock_items_price_pair` | `(price_amount is null) = (price_currency is null)` |
| `ck_stock_items_price_positive` | `price_amount > 0 and price_amount <= 99999999.99` |
| `ck_stock_items_price_two_decimals` | `price_amount = trunc(price_amount, 2)` |
| `ck_stock_items_price_currency` | `price_currency = 'EUR'` |

Existing rows keep `null` in both columns (FR-009).

**Why**: `numeric(10,2)` would silently **round** `19.999` to `20.00` on insert, so an invalid price
would be stored instead of refused (FR-008). An unconstrained `numeric` keeps the value exactly and
lets the `trunc` check refuse it. `19.990` passes (it is 19.99) and is normalised on read (R3).
`varchar(3)` rather than `char(3)`: Hibernate's `ddl-auto: validate` maps `String` to `varchar`, and
`bpchar` would fail validation. A `CHECK` keeps the EUR rule in one place that every writer
(migration, seed, manual SQL) goes through, since there is no write path in the application.

**Alternatives**: a separate `product_prices` table (rejected: one price per product, no history in
scope, an extra join on every catalog read); integer minor units (rejected: operators write prices
by hand in SQL, `1999` is error-prone, and the contract is a decimal amount); no currency column with
EUR hard-coded in Java (rejected: the rule would live in code, not next to the data, and a future
second currency would need a migration anyway).

## R2. The price stays out of the `StockItem` domain aggregate

**Decision**: like `name` (US-04), the price lives only in the table, `StockItemEntity` (read-only,
`updatable = false`) and the catalog read model. `StockItem`, `Reservation` and the mappers used by
the reservation flow are unchanged.

**Why**: no business rule uses the price (FR-012); reservations decide on quantities only. Adding it
to the aggregate would load and carry it through every reservation for nothing. `saveAll` finds the
entity and updates only quantity and time, and `updatable = false` guarantees Hibernate never writes
the price columns, so a reservation can never change a price.

## R3. Read model: `ProductPrice` record and `Optional<ProductPrice>` on `ProductView`

**Decision**: `application/ProductPrice(BigDecimal amount, String currency)`. Its compact constructor
rejects a null or non-positive amount, more than two significant decimals, a value above
99,999,999.99, and any currency other than `EUR`, and normalises the amount to scale 2
(`19.990` → `19.99`, `229` → `229.00`). `ProductView` gains a fourth component
`Optional<ProductPrice> price` (never null). The adapter builds it only when both columns are set.

**Why**: the constitution forbids public methods returning `null`, which includes record accessors.
`Optional` makes "no price" explicit through the layers. The checks duplicate the database checks on
purpose: a row that somehow breaks them fails loudly in the read model instead of reaching a client
as an unusable price. Scale 2 gives every client the same representation.

**Alternative**: a domain value object `Money` (rejected for now: nothing in the domain uses it; R2).

## R4. JSON: `price` is always present; `null` when unpriced

**Decision**: `web/dto/PriceResponse(BigDecimal amount, String currency)`; `ProductResponse` gains
`Optional<PriceResponse> price`. Spring Boot registers Jackson's `Jdk8Module` and the default
inclusion is `ALWAYS`, so `Optional.empty()` serialises as `"price": null` and a present value as an
object. `BigDecimal` serialises as a JSON number (`19.99`, `229.00`), never a string or a double with
drift (FR-003).

**Why**: the field is always present, so clients can tell "no price" from "old server" (FR-001,
FR-002). Keeping `Optional` avoids a `null`-returning accessor.

**Check**: `ProductControllerTest` asserts the raw body text for amounts (`"amount":89.90`) as well as
`jsonPath`, because `jsonPath` reads numbers as doubles.

## R5. OpenAPI: nullable `price` object

**Decision**: `@Schema(implementation = PriceResponse.class)` with a description on the `price`
component, descriptions on `amount` (exclusive minimum 0, two decimals, snapshot list price) and
`currency` (`allowableValues = "EUR"`), and an `OpenApiCustomizer` in `OpenApiConfiguration` that
rewrites `ProductResponse.price` as `oneOf: [{$ref: PriceResponse}, {type: "null"}]`.

**Why** (corrected during implementation): springdoc 2.10.0 emits **OpenAPI 3.1.0**, not 3.0.1. 3.1
has no `nullable`; the annotation attribute `nullable = true` produced `{"type":"null","$ref":…}`, a
sibling `type` next to `$ref` that tools ignore or read as "always null". `ApplicationHealthIT` caught
it and now asserts the exact `oneOf`, and that `PriceResponse` has `amount` (number) and `currency`
(enum `EUR`).

## R6. Local seed: upsert name and price

**Decision**: `R__seed_local_stock.sql` inserts the five sample rows with their EUR prices and, on
conflict, sets `name`, `price_amount` and `price_currency`, never `available_quantity` (FR-011).
Because it is a Flyway repeatable migration, changing its content changes its checksum, so existing
local databases rerun it on the next start and get the prices. Prices: SKU-001 24.99, SKU-002 89.90,
SKU-003 19.99 (the value the Orders README uses in its example), SKU-004 229.00, SKU-005 49.50.

## R7. Governance: ADR 0008 and constitution 1.2.0 (MINOR)

**Decision**: before code, write `docs/adr/0008-product-list-price-in-catalog.md` (Accepted) and amend
the constitution to **1.2.0**: Principle II's purpose becomes "clients can read available stock and
the product's list price", and the `GET /products` / `GET /products/{id}` lines mention the price. The
HTTP surface (paths and methods) is unchanged.

**Why MINOR**: Inventory takes on a new kind of data it owns (the list price) and the catalog's
stated purpose widens. That is materially expanded guidance, not a wording fix, and no existing rule
becomes incompatible, so it is not MAJOR. ADR 0007 gets a note pointing to ADR 0008.

**What the ADR records**: the decision (Inventory owns a single-currency list price, maintained like
names, returned on the catalog); alternatives (a pricing service; prices in the web; prices in
Orders); and the consequence that **Orders still trusts the client's `unitPrice`** (ecommerce-web
A-13). Fixing that needs an event or contract change across services and is a follow-up story.

## R8. No event change

**Decision**: no Kafka payload changes; `ecommerce-infra/docs/events.md` is untouched (FR-016). The
reservation messages do not carry prices and do not need to.

## R9. Tests

| Layer | Test | What it proves |
|---|---|---|
| Unit | `ProductReadModelTest` (extended) | `ProductPrice` invariants and normalisation; `ProductView` with and without a price; null `Optional` refused |
| Unit | `ProductQueryServiceTest` (adjusted) | unchanged behaviour with the new view |
| Web | `ProductControllerTest` (extended) | `price` object and `null`, exact keys, exact amount text, list and single product |
| Integration | `ProductPriceMigrationIT` (new) | V6 on a database with existing rows: price `null`, stock and names kept; each invalid price refused; valid prices accepted |
| Integration | `ProductCatalogReaderAdapterIT` (extended) | maps price and `null`; normalises `19.990` |
| Integration | `LocalSeedIT` (extended) | sample prices set, also on existing rows, quantities kept |
| Integration | `StockItemRepositoryAdapterIT` (extended) | saving stock after a reservation keeps the price |
| Component | `ProductCatalogComponentIT` (extended) | price unchanged after reserve and release, over real HTTP |
| Docs | `ApplicationHealthIT` (extended) | OpenAPI document describes the nullable price |
