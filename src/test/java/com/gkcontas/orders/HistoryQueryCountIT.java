package com.gkcontas.orders;

import static org.assertj.core.api.Assertions.assertThat;

import com.gkcontas.orders.domain.Customer;
import com.gkcontas.orders.domain.CustomerRepository;
import com.gkcontas.orders.domain.OrderRepository;
import com.gkcontas.orders.domain.OrderService;
import com.gkcontas.orders.domain.PurchaseOrder;
import jakarta.persistence.EntityManagerFactory;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Regression test for N+1: the number of SQL statements for one page of
 * history must not depend on the page size. Response time hides this in a
 * test database with ten rows; the statement count does not.
 */
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class HistoryQueryCountIT extends IntegrationTestBase {

    @Autowired
    OrderService service;

    @Autowired
    OrderRepository orders;

    @Autowired
    CustomerRepository customers;

    @Autowired
    EntityManagerFactory emf;

    Long customerId;
    Statistics statistics;

    @BeforeEach
    void customerWithThirtyOrders() {
        String unique = UUID.randomUUID().toString();
        customerId = customers.save(new Customer("Count", unique + "@example.com")).getId();
        for (int i = 0; i < 30; i++) {
            PurchaseOrder order = new PurchaseOrder(customerId);
            order.addItem("A-" + i, 1, 100);
            order.addItem("B-" + i, 2, 50);
            orders.save(order);
        }
        statistics = emf.unwrap(SessionFactory.class).getStatistics();
    }

    private long statementsFor(int size) {
        statistics.clear();
        var page = service.history(customerId, 0, size);
        assertThat(page.content()).hasSize(size);
        assertThat(page.content()).allSatisfy(order -> assertThat(order.items()).hasSize(2));
        return statistics.getPrepareStatementCount();
    }

    @Test
    void statementCountDoesNotGrowWithThePageSize() {
        long small = statementsFor(5);
        long large = statementsFor(25);

        assertThat(large).isEqualTo(small);
        // customer exists + page + count + one batch for every page's items
        assertThat(large).isEqualTo(4);
    }
}
