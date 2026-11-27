-- Load-test data: 2,000 customers, 400,000 orders, ~1.2 million items.
-- Only applied under the "loadtest" profile. setseed makes every run generate
-- the same rows, so two runs against two versions see the same data.
-- Idempotent: does nothing if the customers already exist.
DO $$
BEGIN
    IF (SELECT count(*) FROM customers WHERE email LIKE 'load-%@example.com') >= 2000 THEN
        RETURN;
    END IF;

    PERFORM setseed(0.49);

    INSERT INTO customers (id, name, email, created_at)
    SELECT g, 'Load Customer ' || g, 'load-' || g || '@example.com',
           timestamptz '2024-01-01' + (g || ' minutes')::interval
    FROM generate_series(1, 2000) AS g;

    -- Orders are inserted in random customer order, the way they arrive in
    -- production: one customer's orders end up scattered over the whole table.
    INSERT INTO orders (id, customer_id, status, total_cents, created_at)
    SELECT g,
           1 + floor(random() * 2000)::int,
           (ARRAY['PLACED','PAID','SHIPPED','DELIVERED','CANCELLED'])[1 + floor(random() * 5)::int],
           0,
           timestamptz '2024-01-01' + (random() * interval '700 days')
    FROM generate_series(1, 400000) AS g;

    -- 1 to 5 items per order. The reference to o.id makes the lateral call
    -- correlated, so random() is drawn per order instead of once for all.
    INSERT INTO order_items (order_id, sku, quantity, unit_price_cents)
    SELECT o.id,
           'SKU-' || (1 + floor(random() * 5000)::int),
           1 + floor(random() * 5)::int,
           100 + floor(random() * 20000)::int
    FROM orders o
    CROSS JOIN LATERAL generate_series(1, 1 + floor(random() * 5)::int + (o.id * 0)) AS n;

    UPDATE orders o
    SET total_cents = t.total
    FROM (SELECT order_id, sum(quantity * unit_price_cents) AS total
          FROM order_items GROUP BY order_id) t
    WHERE t.order_id = o.id;

    PERFORM setval(pg_get_serial_sequence('customers', 'id'), 2000);
    PERFORM setval(pg_get_serial_sequence('orders', 'id'), 400000);

    ANALYZE customers;
    ANALYZE orders;
    ANALYZE order_items;
END $$;
