-- The order history filters by customer and sorts by date. Without this index
-- every page is a scan of the whole orders table, twice: once for the page and
-- once for the count that Page needs. The index covers both: the filter, and
-- the sort order, so the first page stops after 20 rows.
CREATE INDEX idx_orders_customer_created ON orders (customer_id, created_at DESC, id DESC);
