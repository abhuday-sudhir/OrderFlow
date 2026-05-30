package com.orderflow.payment_service.service;

import com.orderflow.payment_service.dto.OrderEvent;
import com.orderflow.payment_service.entity.Payment;
import com.orderflow.payment_service.enums.PaymentStatus;
import com.orderflow.payment_service.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentService {
    @Autowired
    PaymentRepository paymentRepository;

    private final KafkaTemplate<String ,OrderEvent> kafkaTemplate;

    @KafkaListener(topics = "inventory.reserved",
    groupId = "payment-group")
    @Transactional
    public void handleInventoryReserved(OrderEvent orderEvent)
    {
        log.info("Processing payment for order: {} amount: {}", orderEvent.getOrderId(), orderEvent.getTotalAmount());
        boolean paymentSuccess = simulatePayment(orderEvent.getTotalAmount());

        Payment payment= Payment.builder()
                .orderId(orderEvent.getOrderId())
                .userId(orderEvent.getUserId())
                .amount(orderEvent.getTotalAmount())
                .status(paymentSuccess ? PaymentStatus.SUCCESS : PaymentStatus.FAILED)
                .failureReason(paymentSuccess ? null : "Insufficient balance")
                .processedAt(LocalDateTime.now())
                .build();

        paymentRepository.save(payment);

        if (paymentSuccess) {
            log.info("Payment SUCCESSFUL for order: {}", orderEvent.getOrderId());
            orderEvent.setEventType("PAYMENT_PROCESSED");
            kafkaTemplate.send("payment.processed", orderEvent.getOrderId(), orderEvent);
        } else {
            log.warn("Payment FAILED for order: {}", orderEvent.getOrderId());
            orderEvent.setEventType("PAYMENT_FAILED");
            orderEvent.setFailureReason("Insufficient balance");
            kafkaTemplate.send("payment.failed", orderEvent.getOrderId(), orderEvent);
        }

    }

    public boolean simulatePayment(Double amount)
    {
        return Math.random()>0.1;
    }

}
