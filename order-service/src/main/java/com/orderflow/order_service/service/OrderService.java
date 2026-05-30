package com.orderflow.order_service.service;

import com.orderflow.order_service.dto.OrderEvent;
import com.orderflow.order_service.dto.OrderRequest;
import com.orderflow.order_service.entity.Order;
import com.orderflow.order_service.enums.OrderStatus;
import com.orderflow.order_service.repository.OrderRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;

@Slf4j
@RequiredArgsConstructor
@Service
public class OrderService {
    @Autowired
    OrderRepository orderRepository;

    private final KafkaTemplate<String , OrderEvent> kafkaTemplate;
    private final RedisTemplate<String, String> redisTemplate;

    private static final String ORDER_TOPIC = "order.placed";

    public Order createOrder(@Valid OrderRequest orderRequest, String userId) {
        String idempotencyKey="idempotency:"+orderRequest.getIdempotencyKey();
        String existingOrderId=redisTemplate.opsForValue().get(idempotencyKey);
        if(existingOrderId!=null)
        {
            log.info("Duplicate request detected, returning existing order: {}", existingOrderId);
            return orderRepository.findById(existingOrderId)
                    .orElseThrow(() -> new RuntimeException("Order not found"));
        }

        Order order= Order.builder()
                .userId(userId)
                .productId(orderRequest.getProductId())
                .quantity(orderRequest.getQuantity())
                .totalAmount(orderRequest.getTotalAmount())
                .status(OrderStatus.PENDING)
                .createdAt(LocalDateTime.now())
                .build();
        Order saved = orderRepository.save(order);

        OrderEvent event = OrderEvent.builder()
                .orderId(saved.getId())
                .userId(userId)
                .productId(orderRequest.getProductId())
                .quantity(orderRequest.getQuantity())
                .totalAmount(orderRequest.getTotalAmount())
                .eventType("ORDER_PLACED")
                .build();

        kafkaTemplate.send(ORDER_TOPIC , saved.getId(), event);
        log.info("Published ORDER_PLACED event for order: {}", saved.getId());

        redisTemplate.opsForValue().set(idempotencyKey, saved.getId(), Duration.ofHours(24));

        return saved;
    }

    @KafkaListener(
            topics = {"payment.processed", "inventory.failed", "payment.failed"},
            groupId = "order-group"
    )
    public void handleOrderOutcome(OrderEvent event) {
        log.info("Received event: {} for order: {}", event.getEventType(), event.getOrderId());

        Order order = orderRepository.findById(event.getOrderId())
                .orElseThrow(() -> new RuntimeException("Order not found: " + event.getOrderId()));

        switch (event.getEventType()) {
            case "PAYMENT_PROCESSED" -> {
                order.setStatus(OrderStatus.CONFIRMED);
                log.info("Order CONFIRMED: {}", order.getId());
            }
            case "INVENTORY_FAILED", "PAYMENT_FAILED" -> {
                order.setStatus(OrderStatus.CANCELLED);
                log.warn("Order CANCELLED: {} reason: {}", order.getId(), event.getFailureReason());
            }
        }

        order.setUpdatedAt(LocalDateTime.now());
        orderRepository.save(order);
    }
    public Order getOrder(String orderId)
    {
        return orderRepository.findById(orderId).orElseThrow(() -> new RuntimeException("Order not found: " + orderId));
    }
}
