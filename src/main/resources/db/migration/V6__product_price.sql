-- V6: optional EUR list price for the read-only catalog (US-05, ADR 0008).
-- See specs/005-product-price/data-model.md §1. Existing rows stay unpriced (null, null): no price is
-- invented. Unconstrained numeric on purpose: numeric(p,2) would round 19.999 instead of refusing it.
alter table stock_items add column price_amount numeric;

alter table stock_items add column price_currency varchar(3);

alter table stock_items
    add constraint ck_stock_items_price_pair check ((price_amount is null) = (price_currency is null));

alter table stock_items
    add constraint ck_stock_items_price_positive check (price_amount > 0 and price_amount <= 99999999.99);

alter table stock_items
    add constraint ck_stock_items_price_two_decimals check (price_amount = trunc(price_amount, 2));

alter table stock_items
    add constraint ck_stock_items_price_currency check (price_currency = 'EUR');
