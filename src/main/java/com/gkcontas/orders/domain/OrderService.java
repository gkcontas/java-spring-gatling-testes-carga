package com.gkcontas.orders.domain;

import com.gkcontas.orders.api.CreateOrderRequest;
import com.gkcontas.orders.api.OrderPageResponse;
import com.gkcontas.orders.api.OrderResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orders;
    private final CustomerRepository customers;

    /**
     * Mapping happens inside the read-only transaction: with open-in-view off,
     * the lazy item collections can only be loaded here.
     */
    @Transactional(readOnly = true)
    public OrderPageResponse history(Long customerId, int page, int size) {
        if (!customers.existsById(customerId)) {
            throw new NotFoundException("customer " + customerId + " not found");
        }
        Page<PurchaseOrder> result =
                orders.findByCustomerIdOrderByCreatedAtDescIdDesc(customerId, PageRequest.of(page, size));
        return new OrderPageResponse(
                result.getContent().stream().map(OrderResponse::from).toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public OrderResponse find(Long orderId) {
        return orders.findById(orderId)
                .map(OrderResponse::from)
                .orElseThrow(() -> new NotFoundException("order " + orderId + " not found"));
    }

    @Transactional
    public OrderResponse create(CreateOrderRequest request) {
        if (!customers.existsById(request.customerId())) {
            throw new NotFoundException("customer " + request.customerId() + " not found");
        }
        PurchaseOrder order = new PurchaseOrder(request.customerId());
        request.items().forEach(line -> order.addItem(line.sku(), line.quantity(), line.unitPriceCents()));
        return OrderResponse.from(orders.save(order));
    }
}
