package com.orderflow.inventory_service.service;

import com.orderflow.inventory_service.dto.OrderEvent;
import com.orderflow.inventory_service.entity.Inventory;
import com.orderflow.inventory_service.repository.InventoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@Slf4j
public class InventoryService {

    @Autowired
    InventoryRepository inventoryRepository;

    @Autowired
    private KafkaTemplate<String , Object> kafkaTemplate;

    @KafkaListener(topics = "order.placed", groupId = "inventory-group")
    @Transactional
    public void handleOrderPlaced(OrderEvent orderEvent)
    {
        log.info("Processing inventory check for order:{}", orderEvent.getOrderId());
        Inventory inventory = inventoryRepository
                .findByProductId(orderEvent.getProductId())
                .orElse(null);

        if (inventory == null || inventory.getAvailableQuantity() < orderEvent.getQuantity()) {
            String reason = inventory == null
                    ? "Product not found: " + orderEvent.getProductId()
                    : "Insufficient stock. Available: " + inventory.getAvailableQuantity()
                    + ", Requested: " + orderEvent.getQuantity();

            log.warn("Inventory check FAILED for order: {} — {}", orderEvent.getOrderId(), reason);

            orderEvent.setEventType("INVENTORY_FAILED");
            orderEvent.setFailureReason(reason);
            kafkaTemplate.send("inventory.failed", orderEvent.getOrderId(), orderEvent);
            return;
        }

        inventory.setAvailableQuantity(inventory.getAvailableQuantity() - orderEvent.getQuantity());
        inventory.setReservedQuantity(inventory.getReservedQuantity() + orderEvent.getQuantity());
        inventory.setUpdatedAt(LocalDateTime.now());
        inventoryRepository.save(inventory);

        log.info("Stock reserved for order: {}. Available now: {}",
                orderEvent.getOrderId(), inventory.getAvailableQuantity());

        orderEvent.setEventType("INVENTORY_RESERVED");
        kafkaTemplate.send("inventory.reserved", orderEvent.getOrderId(), orderEvent);
    }

}
