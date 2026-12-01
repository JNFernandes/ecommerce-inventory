---
description: 'Task list for US-05 Product price in the read-only catalog'
---

# Tasks: Product Price in the Read-Only Catalog (US-05)

**Input**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md) (R1–R9),
[data-model.md](data-model.md), [contracts/products-api.md](contracts/products-api.md),
[quickstart.md](quickstart.md)

**Tests**: Required by constitution VI and VII. Write each test before the code it covers and see it
fail.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: different files, no dependency on an unfinished task
- **[Story]**: US1 price on the catalog, US2 unpriced products, US3 valid prices and local seed

## Rules that apply to every task

- After every task run the four checks of CLAUDE.md (compile, checkstyle, spotless, verify) with
  `JAVA_HOME` on JDK 21. Never move on with a failing check.
- Paths: `M/` = `src/main/java/com/ecommerce/inventory/`, `T/` = `src/test/java/com/ecommerce/inventory/`,
  `R/` = `src/main/resources/`.
- The price never enters `domain/`. No `null` from public methods. Commits `feat(US-05): …`.

---

## Phase 1: Governance (blocks all code, FR-015)

- [X] T001 Write `docs/adr/0008-product-list-price-in-catalog.md` (Accepted, 2026-12-01; Context /
  Decision / Alternatives / Consequences per research R7, including "Orders still trusts the
  client's `unitPrice`"), add its row to `docs/adr/README.md`, and add a dated note to
  `docs/adr/0007-read-only-catalog-api.md` pointing to it
- [X] T002 Amend `.specify/memory/constitution.md` to 1.2.0 (MINOR): Principle II purpose and the two
  catalog lines name the list price; Sync Impact Report on top; Last Amended 2026-12-01. Update the
  HTTP surface line in `CLAUDE.md`

## Phase 2: Foundational (schema and read model)

- [X] T003 [US3] Write `T/infrastructure/persistence/ProductPriceMigrationIT.java` (Flyway to V5,
  insert rows, migrate to latest; pattern of `ProductNameMigrationIT`): existing rows get `null`
  price and keep name and stock; a valid EUR price with two decimals is accepted; each of `0`, `-1`,
  `19.999`, `100000000.00`, amount without currency, currency without amount, `USD` is refused with
  the named constraint. Then create `R/db/migration/V6__product_price.sql` (data-model §1)
- [X] T004 [P] Add `givenPrice(productId, amount, currency)` (amount and currency as `BigDecimal` and
  `String`, both nullable) and `price(productId)` to `T/support/StockFixtures.java`
- [X] T005 [US1] Extend `T/application/ProductReadModelTest.java` (`ProductPrice` accepted and
  normalised to scale 2 for `19.99`, `19.990`, `229`; refused for null, `0`, negative, `19.999`,
  above max, null/`USD`/`eur` currency; `ProductView` with a price and with `Optional.empty()`; a
  null `Optional` refused). Then create `M/application/ProductPrice.java` and add
  `Optional<ProductPrice> price` to `M/application/ProductView.java`; update every `ProductView`
  construction in main and test code

## Phase 3: User Stories 1 and 2 — price or null on both endpoints (P1) 🎯 MVP

- [X] T006 [US1] [US2] Extend `T/infrastructure/persistence/ProductCatalogReaderAdapterIT.java`
  (priced product mapped, `19.990` read as `19.99`, unpriced product → empty) and
  `T/infrastructure/persistence/StockItemRepositoryAdapterIT.java` (saving stock keeps the price).
  Then add the read-only price fields to `M/infrastructure/persistence/StockItemEntity.java` and map
  them in `M/infrastructure/persistence/ProductCatalogReaderAdapter.java`
- [X] T007 [US1] [US2] Extend `T/web/ProductControllerTest.java`: keys now include `price`;
  `price.amount`/`price.currency` on one product and on list items; exact body text
  `"amount":89.90`; unpriced product → `"price":null` (field present). Then create
  `M/web/dto/PriceResponse.java` and add `Optional<PriceResponse> price` with OpenAPI annotations
  (R5) to `M/web/dto/ProductResponse.java`
- [X] T008 [US1] Extend `T/ApplicationHealthIT.java`: `/v3/api-docs` has `ProductResponse.price`
  marked nullable and a `PriceResponse` schema with `amount` and `currency` (enum `EUR`)

## Phase 4: User Story 3 — local sample prices (P2)

- [X] T009 [US3] Extend `T/infrastructure/persistence/LocalSeedIT.java` (five sample prices on a
  fresh database; an existing sample row without a price gets it and keeps its stock). Then update
  `R/db/local/R__seed_local_stock.sql` (data-model §5)

## Phase 5: End to end

- [X] T010 [US1] Extend `T/component/ProductCatalogComponentIT.java`: give the product a price; over
  real HTTP the price is the same before the reservation, after it and after the release

## Phase 6: Polish

- [X] T011 [P] Update `README.md`: HTTP API examples with `price`, a note on `price: null`, the
  sample products table with prices, the Orders caveat (ADR 0008), V6 in the migrations/tables list.
  Update `CLAUDE.md` ("Where things are": price columns, `ProductPrice`, `PriceResponse`, seed)
- [X] T012 Run the four checks; walk [quickstart.md](quickstart.md) steps 1–7 against ecommerce-infra
  (if the stack is not running, record which steps were not run)
  - 2026-12-01: four checks green (240 unit/web tests, 140 integration/component tests, JaCoCo
    met). **Quickstart steps 1–7 not run manually**: a local Inventory instance was already serving
    `localhost:8081` and was left untouched (running US-05 would apply V6 to that local database).
    Steps 1–6 are covered by `LocalSeedIT`, `ProductControllerTest`, `ProductPriceMigrationIT`,
    `ProductCatalogComponentIT` and `ApplicationHealthIT`; run them by hand before the PR.

## Dependencies

T001 → T002 → T003 → (T004 ∥ T005) → T006 → T007 → T008 → T009 → T010 → T011 → T012.
T004 is needed by T006, T009 and T010.
