-- Use only in a fresh disposable PostgreSQL instance.
CREATE ROLE catalog_demo LOGIN PASSWORD 'demo_only';
CREATE SCHEMA shop;
CREATE TABLE shop.customers (id integer PRIMARY KEY);
CREATE TABLE shop.orders (
    id integer PRIMARY KEY,
    customer_id integer NOT NULL REFERENCES shop.customers(id),
    amount integer NOT NULL
);
CREATE TABLE shop.staging (label text);
CREATE TABLE public.hidden (id integer);
INSERT INTO shop.customers VALUES (1);
INSERT INTO shop.orders VALUES (1, 1, 17), (2, 1, 25);
CREATE VIEW shop.order_totals AS SELECT count(*) AS order_count, sum(amount) AS total FROM shop.orders;
CREATE VIEW shop.numbers AS SELECT generate_series(1, 60) AS n;
GRANT USAGE ON SCHEMA shop TO catalog_demo;
GRANT SELECT ON shop.customers, shop.orders, shop.staging, shop.order_totals, shop.numbers TO catalog_demo;
ALTER ROLE catalog_demo SET default_transaction_read_only = on;
