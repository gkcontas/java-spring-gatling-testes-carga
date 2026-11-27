package com.gkcontas.orders.api;

import com.gkcontas.orders.domain.OrderItem;
import com.gkcontas.orders.domain.PurchaseOrder;
import java.time.Instant;
import java.util.List;

public record OrderResponse(
        Long id,
        Long customerId,
        String status,
        long totalCents,
        Instant createdAt,
        List<Item> items) {

    public record Item(String sku, int quantity, long unitPriceCents) {

        static Item from(OrderItem item) {
            return new Item(item.getSku(), item.getQuantity(), item.getUnitPriceCents());
        }
    }

    public static OrderResponse from(PurchaseOrder order) {
        return new OrderResponse(
                order.getId(),
                order.getCustomerId(),
                order.getStatus().name(),
                order.getTotalCents(),
                order.getCreatedAt(),
                order.getItems().stream().map(Item::from).toList());
    }
}
