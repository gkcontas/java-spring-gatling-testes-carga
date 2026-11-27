package com.gkcontas.orders;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.gkcontas.orders.domain.Customer;
import com.gkcontas.orders.domain.CustomerRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class OrderApiIT extends IntegrationTestBase {

    @Autowired
    TestRestTemplate rest;

    @Autowired
    CustomerRepository customers;

    Long customerId;

    @BeforeEach
    void newCustomer() {
        String unique = UUID.randomUUID().toString();
        customerId = customers.save(new Customer("Ada " + unique, unique + "@example.com")).getId();
    }

    private ResponseEntity<JsonNode> placeOrder(Long customer, List<Map<String, Object>> items) {
        return rest.postForEntity("/api/orders", Map.of("customerId", customer, "items", items), JsonNode.class);
    }

    private static Map<String, Object> line(String sku, int quantity, long unitPriceCents) {
        return Map.of("sku", sku, "quantity", quantity, "unitPriceCents", unitPriceCents);
    }

    @Test
    void createsOrderWithTotalComputedOnTheServer() {
        ResponseEntity<JsonNode> response = placeOrder(customerId,
                List.of(line("BOOK-1", 2, 4_990), line("PEN-7", 3, 350)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = response.getBody();
        assertThat(body.get("totalCents").asLong()).isEqualTo(2 * 4_990 + 3 * 350);
        assertThat(body.get("status").asText()).isEqualTo("PLACED");
        assertThat(body.get("items")).hasSize(2);
        assertThat(response.getHeaders().getLocation()).hasToString("/api/orders/" + body.get("id").asLong());

        JsonNode fetched = rest.getForObject(response.getHeaders().getLocation(), JsonNode.class);
        assertThat(fetched.get("totalCents").asLong()).isEqualTo(11_030);
        assertThat(fetched.get("items").get(0).get("sku").asText()).isEqualTo("BOOK-1");
    }

    @Test
    void historyIsPagedNewestFirstWithItems() {
        for (int i = 1; i <= 5; i++) {
            placeOrder(customerId, List.of(line("SKU-" + i, i, 100)));
        }

        JsonNode first = rest.getForObject("/api/customers/" + customerId + "/orders?size=2", JsonNode.class);
        assertThat(first.get("totalElements").asLong()).isEqualTo(5);
        assertThat(first.get("totalPages").asInt()).isEqualTo(3);
        assertThat(first.get("content")).hasSize(2);
        assertThat(first.get("content").get(0).get("items").get(0).get("sku").asText()).isEqualTo("SKU-5");
        assertThat(first.get("content").get(1).get("items").get(0).get("sku").asText()).isEqualTo("SKU-4");

        JsonNode last = rest.getForObject("/api/customers/" + customerId + "/orders?size=2&page=2", JsonNode.class);
        assertThat(last.get("content")).hasSize(1);
        assertThat(last.get("content").get(0).get("totalCents").asLong()).isEqualTo(100);
    }

    @Test
    void historyOfAnotherCustomerDoesNotLeak() {
        placeOrder(customerId, List.of(line("MINE", 1, 100)));
        String unique = UUID.randomUUID().toString();
        Long other = customers.save(new Customer("Grace", unique + "@example.com")).getId();

        JsonNode page = rest.getForObject("/api/customers/" + other + "/orders", JsonNode.class);
        assertThat(page.get("totalElements").asLong()).isZero();
        assertThat(page.get("content")).isEmpty();
    }

    @Test
    void unknownCustomerAndOrderAre404() {
        ResponseEntity<JsonNode> history = rest.getForEntity("/api/customers/999999999/orders", JsonNode.class);
        assertThat(history.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(history.getBody().get("detail").asText()).isEqualTo("customer 999999999 not found");

        ResponseEntity<JsonNode> order = rest.getForEntity("/api/orders/999999999", JsonNode.class);
        assertThat(order.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(order.getBody().get("detail").asText()).isEqualTo("order 999999999 not found");

        ResponseEntity<JsonNode> create = placeOrder(999_999_999L, List.of(line("X", 1, 1)));
        assertThat(create.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void invalidBodyListsEveryViolationInEnglish() {
        ResponseEntity<JsonNode> response = placeOrder(customerId, List.of(line("", 0, -5)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("errors")).extracting(JsonNode::asText).containsExactly(
                "items[0].quantity: quantity must be at least 1",
                "items[0].sku: sku is required",
                "items[0].unitPriceCents: unitPriceCents must not be negative");
    }

    @Test
    void emptyOrderIsRejected() {
        ResponseEntity<JsonNode> response = placeOrder(customerId, List.of());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("errors")).extracting(JsonNode::asText)
                .containsExactly("items: items must not be empty");
    }

    @Test
    void pageSizeIsBounded() {
        ResponseEntity<JsonNode> response =
                rest.getForEntity("/api/customers/" + customerId + "/orders?size=500", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("errors")).extracting(JsonNode::asText)
                .containsExactly("size must be at most 100");
    }

    @Test
    void malformedIdIs400() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/api/orders/abc", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("detail").asText()).isEqualTo("malformed request");
    }
}
