# Implementation Plan: Product Price in the Read-Only Catalog (US-05)

**Branch**: `feature/US-05-product-price` | **Date**: 2026-12-01 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/005-product-price/spec.md`

## Summary

Each catalog product gains a nullable EUR list price, returned as
`"price": { "amount": 19.99, "currency": "EUR" }` (or `null`) on `GET /products` and
`GET /products/{id}`. `V6__product_price.sql` adds two nullable columns to `stock_items`
(`price_amount numeric`, `price_currency varchar(3)`), guarded by named checks: both or neither, more
than 0 and at most 99,999,999.99, at most two decimals, `EUR` only. Existing rows stay unpriced.

As with `name` in US-04, the price lives only in the table, the read-only entity fields and the
catalog read model. The `StockItem` aggregate and the reservation flow are untouched.
`ProductView` gains `Optional<ProductPrice>`; `ProductResponse` gains `Optional<PriceResponse>`,
serialised as an object or `null`. The local seed upserts the five sample prices.

Governance comes first: ADR 0008 and constitution 1.2.0 (MINOR) name the price in Principle II.
Details: [research.md](research.md).

## Technical Context

**Language/Version**: Java 21 (`-Xlint:all -Werror`)

**Primary Dependencies**: Spring Boot 3.5.16, springdoc-openapi 2.10.0 (unchanged). No new dependency.

**Storage**: PostgreSQL 16. New `V6__product_price.sql`; the repeatable local seed changes.

**Testing**: JUnit 5, AssertJ, Mockito, MockMvc (`@WebMvcTest`), Testcontainers PostgreSQL and Kafka,
Awaitility; JaCoCo 80% on `domain` and `application`.

**Target Platform**: Linux container (port 8080) and local JVM (port 8081)

**Project Type**: Single Maven project, event-driven microservice with a read-only HTTP API

**Performance Goals**: Unchanged from US-04 (SC-005): two more columns on the same row read.

**Constraints**: No new endpoint, no write path, no lock on reads, no event change, works without
Kafka.

**Scale/Scope**: 1 migration, 2 new main records, about 5 changed main classes, about 9 changed or new
test classes, ADR + constitution + README + CLAUDE.md.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-checked after Phase 1 design.*

Constitution **1.1.2** at planning time; this feature amends it to **1.2.0** before implementation
(R7).

| Principle | Gate | Pre-design | Post-design |
|---|---|---|---|
| I. Layers | Domain untouched; price mapped in persistence, carried by application records, exposed by web DTOs | ✅ | ✅ R2, R3, data-model §2–4 |
| II. Read-only catalog API | Same two paths, no write method. Purpose widens to the list price → **needs ADR 0008 + amendment first** | ⚠ | ✅ R7 (tasks T001–T002 come before any code) |
| III. Write flow | Unchanged. `updatable = false` on the price fields; reservations never write them | ✅ | ✅ R2 |
| IV. Stock integrity | Unchanged; stock checks and locks untouched | ✅ | ✅ |
| V. Type safety | Records, `Optional` instead of `null`, `BigDecimal` for money, invariants in compact constructors | ✅ | ✅ R3, R4 |
| VI. Test coverage | `ProductPrice` and `ProductView` happy and error tests | ✅ | ✅ R9 |
| VII. Testing strategy | Unit, integration (migration, adapter, seed, repository), component over HTTP, API tests | ✅ | ✅ R9 |
| VIII. Kafka | No event change; `events.md` untouched | ✅ | ✅ R8 |
| IX. Branching | `feature/US-05-product-price` from `main`; `feat(US-05): …` | ✅ | ✅ |
| X. Quality gate | Four checks after every task | ✅ | ✅ |
| Documentation | Javadoc on new records; OpenAPI on new fields; README, CLAUDE.md, ADR index | ✅ | ✅ R5 |

The Principle II gate is resolved by ordering, not by an exception: the ADR and amendment are the
first tasks. Complexity Tracking stays empty.

## Project Structure

### Documentation (this feature)

```text
specs/005-product-price/
├── plan.md                  # This file
├── research.md              # R1–R9
├── data-model.md
├── quickstart.md            # Manual validation
├── contracts/products-api.md  # Delta on the US-04 contract
├── checklists/requirements.md
└── tasks.md                 # /speckit-tasks
```

### Source Code (repository root)

```text
.specify/memory/constitution.md                 1.2.0: Principle II names the list price
docs/adr/0008-product-list-price-in-catalog.md  NEW; README index; note in 0007
src/main/java/com/ecommerce/inventory/
├── application/
│   ├── ProductPrice.java                       NEW record (EUR, > 0, ≤ 2 decimals, scale 2)
│   └── ProductView.java                        + Optional<ProductPrice> price
├── infrastructure/persistence/
│   ├── StockItemEntity.java                    + priceAmount, priceCurrency (updatable = false)
│   └── ProductCatalogReaderAdapter.java        maps the price
└── web/dto/
    ├── PriceResponse.java                      NEW record + @Schema
    └── ProductResponse.java                    + Optional<PriceResponse> price (nullable)
src/main/resources/
├── db/migration/V6__product_price.sql          NEW
└── db/local/R__seed_local_stock.sql            + prices, upsert
src/test/java/com/ecommerce/inventory/
├── application/ProductReadModelTest.java       + ProductPrice, view with price
├── application/ProductQueryServiceTest.java    new ProductView arity
├── web/ProductControllerTest.java              + price object / null / exact text
├── infrastructure/persistence/
│   ├── ProductPriceMigrationIT.java            NEW
│   ├── ProductCatalogReaderAdapterIT.java      + price mapping
│   ├── StockItemRepositoryAdapterIT.java       + saving stock keeps the price
│   └── LocalSeedIT.java                        + prices
├── component/ProductCatalogComponentIT.java    + price unchanged through reserve/release
├── ApplicationHealthIT.java                    + OpenAPI describes price
└── support/StockFixtures.java                  + givenPrice(id, amount, currency), price(id)
README.md, CLAUDE.md
```

**Structure Decision**: Same single module and packages as US-04; no new package.

## Implementation order (input for /speckit-tasks)

1. **Governance**: ADR 0008, ADR index, note in ADR 0007, constitution 1.2.0, CLAUDE.md HTTP line.
2. **Schema**: V6 and `ProductPriceMigrationIT`; `StockFixtures` price helpers.
3. **Read model**: `ProductPrice`, `ProductView` + tests; fix every `ProductView` construction.
4. **Persistence**: entity fields, adapter mapping, `ProductCatalogReaderAdapterIT`,
   `StockItemRepositoryAdapterIT` (price survives a save).
5. **Web**: `PriceResponse`, `ProductResponse`, OpenAPI annotations, `ProductControllerTest`,
   OpenAPI assertion in `ApplicationHealthIT`.
6. **Seed**: prices in the repeatable seed, `LocalSeedIT`.
7. **Component**: `ProductCatalogComponentIT` price assertions.
8. **Docs and validation**: README (examples, sample table, Orders caveat, migrations list),
   CLAUDE.md, quickstart run.

## Follow-ups outside this repository

- **ecommerce-web** US-03 T048: mark `contracts/inventory-price.md` documented with this contract and
  move A-04 to Resolved; then milestone B can start.
- **Orders trusting the client price** (ADR 0008 consequence): a future cross-service story.
- `ecommerce-infra/docs/events.md`: no change.

## Complexity Tracking

No constitution violations to justify.
