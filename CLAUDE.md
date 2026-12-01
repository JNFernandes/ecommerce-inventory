# CLAUDE.md

Inventory microservice: Java 21, Spring Boot 3.5, DDD, event-driven writes, read-only catalog API
over HTTP (constitution 1.2.0, ADR 0007, ADR 0008). The source of truth for
every rule below is `.specify/memory/constitution.md`. If this file and the constitution disagree,
the constitution wins.

## Stack

- Java 21, Spring Boot 3.5, Maven **through the wrapper only** (Maven is not installed: use
  `.\mvnw.cmd` on Windows, `./mvnw` elsewhere)
- Spring Kafka, Spring Web (read-only catalog only), springdoc-openapi 2.10.0 (version pinned in
  `pom.xml`, not in the Boot BOM), Spring Data JPA + PostgreSQL, Flyway, Jakarta Bean Validation
- JUnit 5, AssertJ, Mockito, Testcontainers (PostgreSQL, Kafka), Awaitility, JaCoCo
- Checkstyle (`checkstyle.xml`) and Spotless (palantir-java-format)
- Local infra comes from the `ecommerce-infra` repo (`docker compose up -d` there): PostgreSQL
  `localhost:5433` (db `inventory`, `inventory_user` / `inventory_pass`), Kafka `localhost:9092`
- Local HTTP port is `8081` (kafka-ui uses 8080); the Docker image listens on `8080`
- On this machine `JAVA_HOME` may point at JDK 17. Set it to a JDK 21 before running the wrapper,
  e.g. `$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot'`

## Quality gate (after every task, before every commit)

Run these in order. All four must pass. Fix any failure before moving on.

```powershell
.\mvnw.cmd -B -q compile            # -Xlint:all -Werror: every compiler warning is an error
.\mvnw.cmd -B -q checkstyle:check   # zero violations; warnings are blocking
.\mvnw.cmd -B -q spotless:check     # run .\mvnw.cmd -B -q spotless:apply to fix formatting
.\mvnw.cmd -B verify                # unit (*Test) + integration/component (*IT) + JaCoCo 80% gate
```

Never commit a failing build, a Checkstyle violation or a formatting violation. A task is not done
until all four pass. `verify` needs Docker running (Testcontainers).

## Layering

**Messaging (Kafka listeners) → Application service → Domain → Repository.**

- Listeners (`messaging`): deserialize into an immutable `record` DTO, validate it with Bean
  Validation, call exactly one application service method, acknowledge after the DB save. No logic.
- Application services (`application`): orchestrate and own the transaction. No business rules.
- Domain (`domain`): **all** business logic. Plain Java: no Spring, no `jakarta.persistence`, no
  Kafka imports. Aggregates `StockItem` and `Reservation`; events `StockReserved`,
  `StockRejected`, `StockReleased`.
- Repositories / persistence (`infrastructure`): JPA entities are separate from domain objects and
  mapped explicitly. JPA entities never reach the domain.
- HTTP surface (constitution Principle II, ADR 0007, ADR 0008) is exactly: Actuator health, `GET /products`
  (list with `availableQuantity` and list `price`), `GET /products/{id}`, and the springdoc docs `/v3/api-docs` and
  `/swagger-ui.html` (+ `/v3/api-docs.yaml`, `/v3/api-docs/swagger-config`, viewer resources); Boot's
  internal `/error` is not an API (constitution 1.1.2). **No endpoint creates, changes or
  deletes data**; every state change still arrives as a Kafka event. No GraphQL.
- Controllers: I/O only, call exactly one application **query** service method. Response DTOs are
  immutable `record`s, separate from domain and JPA classes. The catalog query reads `stock_items`
  without locks (never `PESSIMISTIC_WRITE`, never the order lock).
- CORS origins only from `CORS_ALLOWED_ORIGINS` (empty by default, no wildcards or hard-coded
  origins). Port `8081` by default (`SERVER_PORT`), because kafka-ui uses 8080.
- Any write endpoint or any other endpoint needs an accepted ADR and a constitution amendment first.
- Document endpoints with OpenAPI (springdoc) or in `README.md`; test them with MockMvc or a real
  HTTP call in the component tests.

## Write flow (never deviate)

consume → validate → application service → domain → **one PostgreSQL transaction** (stock,
reservation, outcome message to publish, processed-event record) → **after commit** publish to
Kafka → **after the DB save** acknowledge the offset. Never publish inside the transaction. If the
publish fails, write the outbound dead-letter record in its own transaction; never roll back the
committed state.

## Where things are (US-01 reserve, US-02 release, US-03 retry, US-04 catalog, US-05 price)

- Listeners: `messaging/OrderPlacedListener` and `OrderCancelledListener`, each with a parser that
  delegates to `StrictJsonParser` (quantities must be JSON integers, `version` must be 1; failures
  throw `InvalidMessageException`) → one application service call → acknowledge.
- **Both services start their transaction with `OrderLock.lock(orderId)`** (per-order advisory lock,
  ADR 0005), then check `processed_events`. Any new handler touching an order must do the same. Lock
  order is always: order lock, then stock rows by `productId`.
- `ReserveStockService`: lock → processed event (only `RESERVATION_DECIDED` republishes its stored
  message, found by `outcome_event_id`; every other outcome does nothing) → cancellation marker
  (→ `PLACEMENT_CANCELLED`, nothing reserved or published) → existing reservation
  (→ `DUPLICATE_ORDER_IGNORED`) → lock stock, `Reservation.decide`, save stock, reservation,
  `outcome_messages`, `processed_events`.
- `ReleaseStockService`: lock → processed event (only `STOCK_RELEASED` republishes) → no reservation:
  store a `cancellation_markers` row (`CANCELLATION_RECORDED`) or, if one exists,
  `CANCELLATION_IGNORED` → reservation: lock its stock, `Reservation.release` (`RELEASED` /
  `NOTHING_RESERVED` / `ALREADY_RELEASED`), save.
- Request flows publish only through `OutcomePublisher` (publish after commit; failure →
  `outbound_dead_letters` in its own transaction). Only `OutboundRetryService` calls
  `OutboundMessagePublisher` directly (going through `OutcomePublisher` would dead-letter a failed
  retry again). `KafkaOutboundMessagePublisher` turns every send failure, including Spring's
  synchronous `org.springframework.kafka.KafkaException`, into `PublishFailedException`.
- Retry worker (ADR 0006): `infrastructure/scheduling/OutboundRetryScheduler` (`@Scheduled`
  fixed delay, `SmartLifecycle` in the highest phase so it stops first) → `OutboundRetryService.retryDueBatch()`:
  up to `batch-size` rows, **one transaction per row**: `claimNextDue()` (`FOR UPDATE SKIP LOCKED
  LIMIT 1`, `MANDATORY` tx) → publish the stored message unchanged → `markResolved` /
  `recordFailedAttempt` (backoff from `OutboundRetryPolicy`) / `markExhausted` (ERROR log). The first
  failure ends the round; rounds never overlap (lock) and never throw; `stop()` finishes the row in
  progress. Switch: `inventory.outbound-retry.enabled`.
- `recordFailure` upsert (FR-012): a repeated failure for an existing `event_id` leaves `PENDING` and
  `EXHAUSTED` rows as they are except `last_error`; a `RESOLVED` row is reopened as `PENDING`,
  `retry_count` 0, new `next_retry_at`, `resolved_at` null.
- `domain/model/Reservation`: all business rules (`decide`: consolidation, all-or-nothing,
  `FailureKind`, `RejectionReason` with the three exact wire texts; `release`: only
  `RESERVED → RELEASED`, never twice). `ProcessedEvent.outcomeEventId` is present exactly for
  `RESERVATION_DECIDED` and `STOCK_RELEASED`.
- `infrastructure/kafka/KafkaConfiguration`: the `DefaultErrorHandler` (exponential backoff,
  `ConsumedDeadLetterRecoverer`, `InvalidMessageException` not retryable, `commitRecovered`).
  `commitRecovered` only works with ack mode `manual_immediate`; don't change the ack mode.
- `JsonOutboundMessageFactory` + `infrastructure/kafka/message/*Message` records: the JSON contract.
  Field order of the records is the JSON field order.
- Read-only catalog (US-04, ADR 0007): `web/ProductController` (`GET /products`, `GET /products/{id}`)
  → `ProductQueryService` (`list` read-only `REPEATABLE_READ` so items and total share a snapshot;
  `get` read-only; `ProductNotFoundException`) → port `ProductCatalogReader` →
  `infrastructure/persistence/ProductCatalogReaderAdapter` (native page query
  `order by product_id collate "C" limit/offset`, `count()`, `findById`; **no locks**, never the
  order lock). Records: `ProductView`/`ProductPage` (application) → `ProductResponse`/
  `ProductPageResponse` (`web/dto`). `web/ApiExceptionHandler` (extends
  `ResponseEntityExceptionHandler`): every error is a problem detail; `400`s carry `errors[]`
  (`ParameterError`); `500` is generic. `web/QueryParameterGuard` rejects empty or repeated
  `limit`/`offset`. **No class-level `@Validated` on controllers**: `@Min`/`@Max` on `@RequestParam`
  use Spring MVC's built-in validation (a class-level `@Validated` turns violations into `500`s).
  `infrastructure/config/WebCorsConfiguration` (origins from `inventory.http.cors.allowed-origins` =
  `CORS_ALLOWED_ORIGINS`), `OpenApiConfiguration` + `springdoc.*` in `application.yml`.
- List price (US-05, ADR 0008): `stock_items.price_amount` (unconstrained `numeric`, so `19.999` is
  refused by a check instead of rounded) + `price_currency` (`varchar(3)`), both null or both set,
  `> 0`, `<= 99999999.99`, two decimals, `EUR` only (V6 checks). Mapped read-only on
  `StockItemEntity` (`updatable = false`); **never in the `StockItem` aggregate** and never read by
  reservations. `ProductCatalogReaderAdapter` → `application/ProductPrice` (same rules, amount at
  scale 2) inside `ProductView.price` (`Optional`, never null) → `web/dto/PriceResponse` inside
  `ProductResponse.price` (`Optional`, serialised as an object or `"price": null`, always present).
  Orders does not check the price a client sends.
- Tables: `stock_items` (+ `name`, never blank, and optional `price_amount`/`price_currency`, all
  written only by migrations, the local seed or manual SQL),
  `reservations` (+ `released_at`), `reservation_items`,
  `cancellation_markers`, `outcome_messages` (reserve and release outcomes), `processed_events`
  (+ `outcome_event_id`), `outbound_dead_letters` (`PENDING` / `RESOLVED` + `resolved_at`, enforced
  by a check / `EXHAUSTED`), `consumed_dead_letters`.
- Local profile (`application-local.yml`, activated by `spring-boot:run`): seeds SKU-001..SKU-005
  from `db/local/R__seed_local_stock.sql` (upserts names and EUR prices, never quantities). Never put seed data in
  `db/migration`. Any change to `stock_items` columns must keep that seed valid: `LocalSeedIT` runs
  it after the versioned migrations.

## Stock rules

- Stock never goes negative: enforced in the domain **and** by a DB `CHECK` constraint.
- All items of an order are reserved, or none. A rejected order changes no stock. An unknown
  product rejects the whole order.
- Lock stock rows with `PESSIMISTIC_WRITE` in ascending `productId` order through the single
  repository method for it (ADR 0002). Never lock stock rows one by one.
- One reservation per `orderId` (unique constraint). Release at most once; releasing something
  never reserved, rejected or already released is a logged no-op.
- A cancellation that arrives before the placement leaves a marker; the later placement reserves
  nothing. `PlaceCancelRaceIT` proves a cancelled order never ends `RESERVED`; it fails if the order
  lock is removed.

## Event contracts

- Source of truth: `../ecommerce-infra/docs/events.md`. Any event change updates that file too.
- Consumed: `orders.order-placed` (reserve), `orders.order-cancelled` (release).
- Produced: `inventory.stock-reserved`, `inventory.stock-rejected`, `inventory.stock-released`.
- Envelope: `eventId` (UUID), `occurredAt` (ISO 8601), `aggregateId` (UUID), `version` (int). JSON.
- `inventory.*`: `aggregateId` = reservation id, order in `orderId`. `orders.*`: `aggregateId` =
  order id. Kafka key = `aggregateId`.
- Consumers: idempotent by `eventId` (processed-events table, same transaction), retry with
  exponential backoff, then consumed-message dead-letter table and commit the offset.
- Producer failure after commit: log with full context, store in the outbound dead-letter table;
  the retry worker uses `FOR UPDATE SKIP LOCKED` and republishes with the same `eventId`.
- Startup never waits for Kafka: `spring.kafka.listener.auto-startup=false` and
  `KafkaListenerStarter` starts the containers in the background on `ApplicationReadyEvent`.
  Don't add code that connects to Kafka during context refresh.

## Code rules

- No raw types; no unchecked casts without a justified, narrowly scoped `@SuppressWarnings`.
- Public methods never return `null`: use `Optional` or throw.
- Statuses are enums (`ReservationStatus`), never string literals.
- Domain errors are domain exception types. Never swallow exceptions, never catch `Throwable` /
  `Error`, never `System.out` / `printStackTrace` (Checkstyle enforces these).
- Javadoc on every public class, method and interface; every top-level package has a
  `package-info.java`.
- Schema changes only through new Flyway migrations (`V<n>__description.sql`); never edit an
  applied one. `ddl-auto` stays `validate`.

## Tests

- Domain: pure JUnit 5 + AssertJ (no Spring, DB or Kafka). Application: Mockito mocks allowed.
- Each domain method and application service method: at least one happy path and one error/edge
  case.
- Integration (`*IT`): repositories and migrations on real PostgreSQL (Testcontainers, no H2).
- Component (`*IT`): full context, real PostgreSQL and Kafka; simulate other services by producing
  events; assert asynchronously with Awaitility (no `Thread.sleep`).
- Names describe behaviour: `@DisplayName("should reject the whole order when one item has
  insufficient stock")`.
- Test support in `src/test/java/.../support`: singleton containers (`PostgresTestContainer`,
  `KafkaTestContainer`), `AbstractPostgresIT` (Kafka unreachable on purpose), `AbstractComponentIT`
  (real Kafka, `RANDOM_PORT`, `httpGet` / `availableQuantityFromApi`), `TestKafkaClient`,
  `StockFixtures` (`given(id, qty)` names the product after its id; `given(id, name, qty)`),
  `DatabaseCleaner`.
- Web (`web/*Test`): `@WebMvcTest(ProductController.class)` + `@EnableConfigurationProperties(
  InventoryProperties.class)` (the slice does not bind it). Set `inventory.http.cors.allowed-origins`
  explicitly in every web test, empty included: a `CORS_ALLOWED_ORIGINS` left in the shell must
  never decide a result.
- `ApplicationHealthIT` checks that no HTTP mapping exists beyond the permitted surface (constitution
  Principle II); a new endpoint fails it until the constitution and that list are updated.
- Component tests: put every `@MockitoSpyBean`/`@MockitoBean` and property override in
  `AbstractComponentIT`, never in a subclass. A second Spring context would start a second listener
  in the same consumer group and steal messages from the first.
- The retry worker is off in `AbstractPostgresIT` and `ApplicationHealthIT`. Every context that runs
  it (`AbstractComponentIT`, `OutboundRetryWithoutKafkaIT`, `OutboundRetryShutdownIT`) uses its own
  database from `PostgresTestContainer.isolatedDatabase(name)`: cached contexts stay alive, and a
  live worker on the shared database would process other tests' rows.
- A test that starts the app with `SpringApplicationBuilder` must pass settings as `--` arguments;
  `.properties(...)` are defaults that `application.yml` overrides (it would hit the local database).
- The local `orders.order-placed` topic in ecommerce-infra may contain old Orders test messages; a
  new consumer group reads them from the beginning on first start.

## Branches and commits

- Branches: `feature/US-XX-short-description`, `fix/US-XX-short-description`,
  `chore/short-description`. One branch per user story, created from an up-to-date `main` before
  any work. Never commit to `main`. Delete branches after merge.
- `/speckit.specify`: clean tree → `git checkout main && git pull` → create the feature branch →
  only then write the spec. Never write spec files on `main`.
- Conventional Commits with scope: `feat(US-01): add reserve stock handler`,
  `test(US-01): ...`, `docs(US-01): ...`; `chore:`, `build:`, `docs:` for non-story work.
- PRs reference the story: "Implements US-01: Reserve stock".

## Docs

- ADRs in `docs/adr/` (`NNNN-short-title.md`, never renumbered, indexed in `docs/adr/README.md`,
  superseded ones kept). Current: 0001 PostgreSQL, 0002 ordered pessimistic locks, 0003 parallel
  saga participation, 0004 outcome stored with the reservation (publish after commit, republish on
  redelivery), 0005 per-order lock and cancellation markers (placement vs cancellation race),
  0006 outbound retry worker (one row per transaction, SKIP LOCKED, fail fast, SmartLifecycle stop),
  0007 read-only catalog API (`GET /products`, `GET /products/{id}`; no write endpoints), 0008 product
  list price in the catalog (single currency EUR, nullable, Orders still trusts the client price).
- Feature specs, plans and tasks live in `specs/NNN-name/` (Spec Kit).
- Keep `README.md`, this file and the `Dockerfile` up to date with behaviour changes.
