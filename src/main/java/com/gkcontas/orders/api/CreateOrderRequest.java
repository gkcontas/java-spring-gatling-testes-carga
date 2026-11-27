package com.gkcontas.orders.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CreateOrderRequest(
        @NotNull(message = "customerId is required")
        Long customerId,

        @NotEmpty(message = "items must not be empty")
        @Size(max = 50, message = "an order accepts at most 50 items")
        List<@Valid @NotNull(message = "item must not be null") Line> items) {

    public record Line(
            @NotBlank(message = "sku is required")
            @Size(max = 40, message = "sku must have at most 40 characters")
            String sku,

            @Min(value = 1, message = "quantity must be at least 1")
            @Max(value = 1000, message = "quantity must be at most 1000")
            int quantity,

            @NotNull(message = "unitPriceCents is required")
            @PositiveOrZero(message = "unitPriceCents must not be negative")
            Long unitPriceCents) {
    }
}
