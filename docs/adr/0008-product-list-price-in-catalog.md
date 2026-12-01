# 0008. Product list price in the read-only catalog

- **Status**: Accepted
- **Date**: 2026-12-01

## Context

The read-only catalog (ADR 0007, US-04) shows each product's id, name and available quantity. No
service in the system owns a product's price:

- Orders requires `items[].unitPrice` when an order is placed, and records whatever the client sends.
- The web storefront (ecommerce-web US-03) must show unit prices and an estimated subtotal, and must
  send a `unitPrice` with each order, but its rules forbid inventing a value that no service
  documents. Its checkout is blocked until a price is documented.

Inventory already owns the product list (the catalog is the set of `stock_items`) and serves it
publicly over HTTP, so it is the closest owner. Constitution 1.1.2 (Principle II) states that HTTP
exists "only so clients can read available stock", so returning a price needs a recorded decision and
an amendment.

## Decision

Inventory owns a **single-currency list price** per product and returns it on the existing catalog
endpoints.

1. Each product has either no price or a price made of an amount and a currency. The amount is
   greater than 0, at most 99,999,999.99, with at most two decimals. The currency is `EUR`, the only
   one allowed for now. Database checks enforce these rules.
2. `GET /products` and `GET /products/{id}` return `"price": { "amount": 19.99, "currency": "EUR" }`,
   or `"price": null` for an unpriced product. The paths, methods and every other field are
   unchanged.
3. Prices are maintained like names: through Flyway migrations, the local seed or manual SQL. There
   is still no write endpoint, and the reservation flow never reads or writes a price.
4. Products that existed before this decision stay unpriced. No price is invented by a backfill.
5. No Kafka event changes.

Constitution 1.2.0 names the list price in Principle II.

### Alternatives considered

- **A pricing (or product) service.** It is the long-term shape if prices gain rules (promotions,
  taxes, currencies). Rejected for now: a new service, database and deployment only to serve one
  number per product.
- **Prices in the web app.** Rejected: duplicates the product list outside its owner, goes stale, and
  any client could send any price anyway.
- **Prices in Orders.** Rejected: Orders has no product list, and the storefront needs prices before
  an order exists.

## Consequences

- The web can show prices and an estimate, and send a `unitPrice` that comes from the product's
  owner.
- **Orders still trusts the client's `unitPrice`.** A client can send any price and Orders records it.
  The catalog price is for display. Making Orders charge Inventory's price (by an event carrying
  prices, or Orders reading the catalog) is a separate, cross-service story.
- One currency simplifies every client (no mixed-currency carts). Supporting another currency means
  relaxing one database check and deciding how carts mix currencies.
- `stock_items` now holds catalog data (name, price) next to stock. If the catalog grows (images,
  descriptions, categories), splitting it from stock becomes worth an ADR.
- Operators must set prices in SQL until a product-management story exists.
