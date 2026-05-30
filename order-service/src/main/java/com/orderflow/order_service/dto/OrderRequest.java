package com.orderflow.order_service.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class OrderRequest {


        @NotBlank(message = "Product ID is required")
        private String productId;

        @Min(value = 1, message = "Quantity must be at least 1")
        private Integer quantity;

        @NotNull(message = "Total amount is required")
        @Positive(message = "Total amount must be positive")
        private Double totalAmount;

        @NotBlank(message = "Idempotency key is required")
        private String idempotencyKey;


}
