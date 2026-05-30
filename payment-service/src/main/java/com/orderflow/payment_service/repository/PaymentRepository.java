package com.orderflow.payment_service.repository;

import com.orderflow.payment_service.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment,String> {
    Optional<Payment> findByOrderId(String orderId);
}
