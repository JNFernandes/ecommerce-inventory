# Feature Specification: Product Price in the Read-Only Catalog (US-05)

**Feature Branch**: `feature/US-05-product-price`

**Created**: 2026-12-01

**Status**: Draft

**Input**: User description: "Expose a product unit price on the read-only catalog so the web
storefront can show prices, an estimated subtotal, and send `unitPrice` when placing an order.
One currency for every product: EUR. Shape on `GET /products` and `GET /products/{id}`:
`\"price\": { \"amount\": 19.99, \"currency\": \"EUR\" }`. Requested by ecommerce-web US-03
(contract request `specs/003-cart-checkout/contracts/inventory-price.md`, assumption A-04)."

## Context

Inventory owns the product catalog (ADR 0007, US-04): id, name and available quantity, read-only
over HTTP. Nobody in the system owns a product's price. The web cart (ecommerce-web US-03) cannot
show prices or an estimate, and it cannot place an order, because Orders requires a `unitPrice` for
every item and the web may not invent one. The web's milestone B is blocked until a price is
documented here.

This feature adds a **list price** to each product and returns it on the two existing catalog
endpoints. It adds no endpoint and no way to change a price over HTTP. Field names, the JSON shape
and the currency are the agreed external contract with the web, so the spec states them; how they
are stored belongs in the plan.

Two existing rules are affected and need a recorded decision before implementation (constitution
Governance, Principle II): the catalog's purpose ("clients can read available stock") widens to
include the price, and Inventory becomes the owner of a product's list price.

## Clarifications

### Session 2026-12-01

- Q: Which currency? → A: EUR for every product. The currency is still returned on each product so
  clients never hard-code it.
- Q: JSON shape? → A: A nested object `price: { amount, currency }` on each product, in the list
  and in the single-product answer.
- Q: What about products created before this feature, which have no known price? → A: They have no
  price (`price: null`) until one is set; no price is invented by a backfill.
- Q: Does Orders start trusting Inventory's price? → A: Not in this feature. Orders keeps accepting
  the client's `unitPrice`; the risk is recorded in the ADR as a follow-up.

## User Scenarios & Testing *(mandatory)*

The "users" are client applications (the web storefront and cart, and people trying the system by
hand) and the operators who maintain the catalog data.

### User Story 1 - See each product's price in the catalog (Priority: P1)

A client listing the catalog or looking up one product gets the product's unit price and its
currency next to the name and available quantity.

**Why this priority**: It is the whole value: the cart can show prices and an estimate, and the
checkout can send a `unitPrice` that came from the service that owns the product.

**Independent Test**: With priced products, request the list and one product; verify each carries
`price.amount` and `price.currency` `EUR` with the stored values, and that the rest of the answer is
unchanged.

**Acceptance Scenarios**:

1. **Given** `SKU-003` priced at 19.99 EUR with 100 available, **When** a client requests
   `GET /products/SKU-003`, **Then** the response is `200` with `id`, `name`, `availableQuantity`
   100 and `price` `{ "amount": 19.99, "currency": "EUR" }`.
2. **Given** `SKU-001` (24.99 EUR), `SKU-002` (89.90 EUR) and `SKU-005` (49.50 EUR, 0 available),
   **When** a client requests `GET /products`, **Then** every item carries its own `price`, in the
   same order and with the same paging fields as before.
3. **Given** a product priced at 89.90 EUR, **When** it is read, **Then** `price.amount` is the
   JSON number `89.9` or `89.90` (numerically 89.90), never a string and never a rounded value such
   as `90`.
4. **Given** a product with 0 available, **When** it is read, **Then** it still shows its price.
5. **Given** an order reserves units of a priced product, **When** the product is read afterwards,
   **Then** its `availableQuantity` changes and its `price` does not.

---

### User Story 2 - Products without a price are clearly marked (Priority: P1)

A client reading a product that has no price yet gets `price: null`, not an invented value, so it
can show "Price unavailable" and refuse to place an order for it.

**Why this priority**: Existing products have no known price. Inventing one would let customers
order at a wrong price; the web already handles a missing price safely.

**Independent Test**: With one priced and one unpriced product, request both; verify the unpriced
one has `price` `null` and every other field as usual, and the priced one is unaffected.

**Acceptance Scenarios**:

1. **Given** a product that existed before this feature and was never priced, **When** it is read,
   **Then** the response is `200` with `price` `null` (the field is present, its value is null).
2. **Given** a list mixing priced and unpriced products, **When** it is requested, **Then** each item
   shows its own price or `null`; one unpriced product never breaks the list.

---

### User Story 3 - Operators keep prices valid and the local sample products priced (Priority: P2)

Operators set prices through the database (as with names, US-04), and the service refuses to store
a price that clients could not use. Developers starting the service locally get realistic prices on
the sample products.

**Why this priority**: Needed so the web can be built and tried against real data, and so no
invalid price ever reaches a client; the catalog already delivers value without it.

**Independent Test**: Try to store each kind of invalid price and verify it is refused; start
locally and verify the five sample products carry the documented prices, also on a local database
where they already existed.

**Acceptance Scenarios**:

1. **Given** the local profile, **When** the service starts, **Then** `SKU-001` 24.99, `SKU-002`
   89.90, `SKU-003` 19.99, `SKU-004` 229.00 and `SKU-005` 49.50, all EUR, are set, also on a local
   database where these products already existed without a price; their available quantities are
   not reset.
2. **Given** an operator tries to store a price of 0, a negative price, a price with more than two
   decimals, an amount without a currency, a currency without an amount, or a currency other than
   EUR, **When** the change is saved, **Then** it is refused and the product keeps its previous
   price.
3. **Given** any catalog, **When** a client sends `POST`, `PUT`, `PATCH` or `DELETE` to `/products`
   or `/products/{id}`, **Then** the answer is still `405` and no price changes.

---

### Edge Cases

- **Price changes between reading the catalog and placing an order**: the catalog shows a snapshot,
  like the quantity. The client treats it as indicative; Orders still records the client's
  `unitPrice` (see Assumptions).
- **Large prices**: amounts up to 99,999,999.99 are accepted and returned exactly; larger values are
  refused when stored.
- **Whole-number prices** (for example 229.00): returned as a JSON number equal to 229; clients
  format the two decimals themselves.
- **A product's price is removed** (set back to no price by an operator): it is read as `null`.
- **The database is unreachable**: unchanged from US-04 (generic `500`, no internal details).
- **Kafka is unreachable**: unchanged; the price is read from the database only.

## Requirements *(mandatory)*

### Functional Requirements

**Price on the catalog**

- **FR-001**: Each product returned by `GET /products` and `GET /products/{id}` MUST hold exactly
  `id`, `name`, `availableQuantity` and `price`. No other field changes name, type or meaning.
- **FR-002**: `price` MUST be either `null` (the product has no price) or an object holding exactly
  `amount` and `currency`.
- **FR-003**: `price.amount` MUST be a JSON number greater than 0 with at most two decimal places,
  equal to the stored amount (no rounding, no floating-point drift such as `19.990000001`).
- **FR-004**: `price.currency` MUST be the three-letter ISO 4217 code `EUR`.
- **FR-005**: A product with 0 units available MUST still show its price.
- **FR-006**: Reading a price MUST NOT lock stock or delay reservations (unchanged US-04 rules).

**Price data**

- **FR-007**: A price MUST be stored with its product, as an amount and a currency that are either
  both present or both absent.
- **FR-008**: Storing a price that is 0 or less, has more than two decimals, exceeds
  99,999,999.99, lacks its amount or currency, or uses a currency other than `EUR` MUST be refused,
  leaving the product unchanged.
- **FR-009**: Products that exist before this feature MUST get no price (`null`); the schema change
  MUST NOT invent one.
- **FR-010**: Prices MUST NOT be changeable through HTTP; they are maintained through migrations,
  the local seed, or manual database changes, like names.
- **FR-011**: The local sample products MUST get these EUR prices: `SKU-001` 24.99, `SKU-002`
  89.90, `SKU-003` 19.99, `SKU-004` 229.00, `SKU-005` 49.50. Starting locally MUST set them also on
  a local database where the products already exist, without changing their available quantities.
- **FR-012**: Reserving and releasing stock MUST NOT read, change or depend on prices.

**Documentation and governance**

- **FR-013**: The OpenAPI documentation MUST describe `price`, `price.amount` and `price.currency`,
  including that `price` may be `null` and that the amount is a snapshot list price.
- **FR-014**: The README MUST show the price in the endpoint examples, list the sample prices, and
  state that Orders does not yet check the price a client sends.
- **FR-015**: The decision that Inventory owns the list price and returns it on the catalog MUST be
  recorded in an ADR, and the constitution MUST be amended to name the price in the catalog's
  purpose, before implementation starts.
- **FR-016**: No Kafka event and no topic MUST change; `ecommerce-infra/docs/events.md` stays as it
  is.

### Key Entities *(include if feature involves data)*

- **Product (catalog view)**: gains a price. Id, name, available quantity, price (or none).
- **Price**: an amount greater than 0 with at most two decimals, and the currency `EUR`. A
  list price for display and for the client to send with its order; not a promise of what Orders
  will charge.
- **Stock item** (existing): its stored row gains the price. The reservation logic never uses it.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100% of priced products return the exact stored amount and `EUR` on both endpoints.
- **SC-002**: 100% of products without a price return `price` `null`, and the list containing them
  still answers successfully.
- **SC-003**: 100% of the invalid prices listed in User Story 3 are refused when stored.
- **SC-004**: The web developer can build price display and the order's `unitPrice` against the
  documentation alone (the web contract request moves to "documented" without further questions).
- **SC-005**: Catalog response times stay within the US-04 targets (page of 200 and a single
  lookup each under 500 ms with 10,000 products on a developer machine).
- **SC-006**: No reservation, release or published event changes behaviour (all existing tests pass
  unchanged).

## Assumptions

- **One currency**: every product is priced in EUR. Supporting other currencies is a future change
  (it relaxes one rule; the contract already carries the currency).
- **List price only**: no discounts, taxes, price history, tiers or per-customer prices. The amount
  is what the web shows and sends as `unitPrice`.
- **Orders still trusts the client** (ecommerce-web A-13): Orders records the `unitPrice` the client
  sends and does not compare it with Inventory's price. Closing that gap (for example by putting the
  price into an event or having Orders read it) is a separate, cross-service story.
- **Who sets prices**: operators, through migrations, the local seed, or manual SQL, the same way as
  names; there is no admin UI or write endpoint.
- **Field naming**: `price` with `amount` and `currency`, the shape the web asked for; the web will
  adapt its adapter to it.
- **Dependencies**: only the shared database. ecommerce-web will consume the contract in its US-03
  milestone B; no other service changes.
- **Out of scope**: write endpoints, price changes over HTTP, multiple currencies, taxes, discounts,
  Orders validating prices, price events.
