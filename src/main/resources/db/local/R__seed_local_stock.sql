-- Local development only (FR-026): sample products for trying the flow against ecommerce-infra.
-- Loaded only by the 'local' Spring profile (application-local.yml); never in tests or production.
-- Names (US-04 FR-019) and EUR list prices (US-05 FR-011) are upserted; quantities of existing rows
-- are never reset, and rows are never duplicated when this runs again.
insert into stock_items (product_id, name, available_quantity, updated_at, price_amount, price_currency)
values ('SKU-001', 'Wireless Mouse', 10, now(), 24.99, 'EUR'),
       ('SKU-002', 'Mechanical Keyboard', 25, now(), 89.90, 'EUR'),
       ('SKU-003', 'USB-C Hub', 100, now(), 19.99, 'EUR'),
       ('SKU-004', '27-inch Monitor', 5, now(), 229.00, 'EUR'),
       ('SKU-005', 'Webcam HD', 0, now(), 49.50, 'EUR')
on conflict (product_id) do update
    set name = excluded.name,
        price_amount = excluded.price_amount,
        price_currency = excluded.price_currency;
