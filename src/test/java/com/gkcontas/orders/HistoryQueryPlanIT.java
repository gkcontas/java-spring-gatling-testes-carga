package com.gkcontas.orders;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Guards the plan of the history query, not only its result: on a table with
 * a realistic number of rows, the planner must use the index instead of a
 * sequential scan. A result-only test passes either way.
 */
class HistoryQueryPlanIT extends IntegrationTestBase {

    @Autowired
    JdbcTemplate jdbc;

    long customerId;

    @BeforeEach
    void manyOrdersFromManyCustomers() {
        List<Long> ids = jdbc.queryForList("""
                INSERT INTO customers (name, email)
                SELECT 'Plan ' || g, 'plan-' || gen_random_uuid() || '@example.com'
                FROM generate_series(1, 200) g
                RETURNING id
                """, Long.class);
        customerId = ids.get(0);
        jdbc.update("""
                INSERT INTO orders (customer_id, status, total_cents, created_at)
                SELECT (?::bigint[])[1 + g % 200], 'PLACED', 100, now() - (g || ' minutes')::interval
                FROM generate_series(1, 20000) g
                """, (Object) ids.toArray(Long[]::new));
        jdbc.execute("ANALYZE orders");
    }

    @Test
    void historyPageUsesTheCustomerIndex() {
        String plan = String.join("\n", jdbc.queryForList("""
                EXPLAIN SELECT * FROM orders WHERE customer_id = ?
                ORDER BY created_at DESC, id DESC LIMIT 20
                """, String.class, customerId));

        assertThat(plan).contains("idx_orders_customer_created").doesNotContain("Seq Scan");
    }

    @Test
    void countForThePageAlsoAvoidsTheFullScan() {
        String plan = String.join("\n", jdbc.queryForList(
                "EXPLAIN SELECT count(*) FROM orders WHERE customer_id = ?", String.class, customerId));

        assertThat(plan).contains("idx_orders_customer_created").doesNotContain("Seq Scan");
    }
}
