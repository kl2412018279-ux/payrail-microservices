package com.payrail.payment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payrail.payment.domain.OutboxEvent;
import com.payrail.payment.domain.PaymentTransfer;
import com.payrail.payment.repository.OutboxEventRepository;
import com.payrail.payment.repository.PaymentTransferRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentPersistenceService {

    private final PaymentTransferRepository transferRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public PaymentPersistenceService(
            PaymentTransferRepository transferRepository,
            OutboxEventRepository outboxRepository,
            ObjectMapper objectMapper) {
        this.transferRepository = transferRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    public record PaymentSettledEvent(
            UUID eventId,
            UUID transferId,
            UUID sourceWalletId,
            UUID destinationWalletId,
            BigDecimal amount,
            String currency,
            String reference,
            Instant settledAt) {}

    @Transactional
    public PaymentTransfer saveSettledTransferWithOutbox(PaymentTransfer transfer) {
        PaymentTransfer saved = transferRepository.save(transfer);
        UUID eventId = UUID.randomUUID();
        PaymentSettledEvent event = new PaymentSettledEvent(
                eventId,
                saved.getId(),
                saved.getSourceWalletId(),
                saved.getDestinationWalletId(),
                saved.getAmount(),
                saved.getCurrency(),
                saved.getReference(),
                saved.getCreatedAt() != null ? saved.getCreatedAt() : Instant.now());
        try {
            String json = objectMapper.writeValueAsString(event);
            outboxRepository.save(new OutboxEvent(
                    eventId, "PaymentTransfer", saved.getId(), "PAYMENT_SETTLED", json));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox event", e);
        }
        return saved;
    }

    @Transactional
    public PaymentTransfer saveFailedTransfer(PaymentTransfer transfer) {
        return transferRepository.save(transfer);
    }
}