package com.payrail.payment.repository;

import com.payrail.payment.domain.PaymentTransfer;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentTransferRepository extends JpaRepository<PaymentTransfer, UUID> {
    Optional<PaymentTransfer> findByIdempotencyKey(String idempotencyKey);
}