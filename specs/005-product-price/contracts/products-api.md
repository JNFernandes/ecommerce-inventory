# Contract: Products API, price (US-05)

This file describes what US-05 changes in [the US-04 contract](../../004-products-api/contracts/products-api.md).
Paths, parameters, paging, error bodies, CORS and status codes are unchanged. The generated OpenAPI
document (`/v3/api-docs`) must match this file.

## Product object

Every product in `GET /products` `items[]` and the body of `GET /products/{id}` holds exactly:

| Field | Type | Notes |
|---|---|---|
| `id` | string | unchanged |
| `name` | string | unchanged |
| `availableQuantity` | integer ≥ 0 | unchanged |
| `price` | object or `null` | **new**. `null` when the product has no price yet. Always present |
| `price.amount` | number | > 0, at most 99999999.99, exactly two decimals as stored (`19.99`, `89.90`, `229.00`). A snapshot list price |
| `price.currency` | string | ISO 4217 code. Always `EUR` today; clients must still read it rather than assume it |

## Examples

`GET /products/SKU-003` → `200`

```json
{
  "id": "SKU-003",
  "name": "USB-C Hub",
  "availableQuantity": 100,
  "price": { "amount": 19.99, "currency": "EUR" }
}
```

`GET /products?limit=2&offset=3` → `200`

```json
{
  "items": [
    { "id": "SKU-004", "name": "27-inch Monitor", "availableQuantity": 5,
      "price": { "amount": 229.00, "currency": "EUR" } },
    { "id": "SKU-005", "name": "Webcam HD", "availableQuantity": 0,
      "price": { "amount": 49.50, "currency": "EUR" } }
  ],
  "total": 5,
  "limit": 2,
  "offset": 3
}
```

A product without a price:

```json
{ "id": "SKU-LEGACY", "name": "SKU-LEGACY", "availableQuantity": 3, "price": null }
```

## Meaning for clients

- The price is a **list price snapshot** for display and for the client to send as Orders'
  `items[].unitPrice`. It can change after it is read.
- **Orders does not check it** (yet): Orders records whatever `unitPrice` the client sends. See
  ADR 0008.
- A `null` price means the product cannot be priced; a client must not invent one and should not let
  it be ordered.
