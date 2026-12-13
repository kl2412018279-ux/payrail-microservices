package com.payrail.ledger.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payrail.ledger.domain.LedgerEntry;
import com.payrail.ledger.domain.ProcessedEvent;
import com.payrail.ledger.repository.LedgerEntryRepository;
import com.payrail.ledger.repository.ProcessedEventRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class PaymentSettledListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentSettledListener.class);
    private static final BigDecimal AML_THRESHOLD = new BigDecimal("10000.00");

    private final ProcessedEventRepository processedEventRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final ObjectMapper objectMapper;
    private final String topic;

    public PaymentSettledListener(
            ProcessedEventRepository processedEventRepository,
            LedgerEntryRepository ledgerEntryRepository,
            ObjectMapper objectMapper,
            @Value("${payrail.kafka.topic}") String topic) {
        this.processedEventRepository = processedEventRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.objectMapper = objectMapper;
        this.topic = topic;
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

    @KafkaListener(topics = "${payrail.kafka.topic}", groupId = "ledger-audit-group")
    @Transactional
    public void onPaymentSettled(String rawPayload) throws Exception {
        PaymentSettledEvent event = objectMapper.readValue(rawPayload, PaymentSettledEvent.class);

        if (processedEventRepository.existsById(event.eventId())) {
            log.info("Skipping already processed Kafka event {}", event.eventId());
            return;
        }

        processedEventRepository.save(new ProcessedEvent(event.eventId(), topic));

        boolean riskFlagged = event.amount().compareTo(AML_THRESHOLD) >= 0;
        String riskReason = riskFlagged ? "HIGH_VALUE_THRESHOLD_MYR_10000" : null;
        UUID journalId = UUID.randomUUID();

        LedgerEntry debitLine = new LedgerEntry(
                journalId, event.transferId(), event.sourceWalletId(), "DEBIT",
                event.amount(), event.currency(), event.reference(), riskFlagged, riskReason);

        LedgerEntry creditLine = new LedgerEntry(
                journalId, event.transferId(), event.destinationWalletId(), "CREDIT",
                event.amount(), event.currency(), event.reference(), riskFlagged, riskReason);

        ledgerEntryRepository.saveAll(List.of(debitLine, creditLine));
        log.info("Recorded balanced double-entry journal {} for transfer {} (riskFlagged={})",
                journalId, event.transferId(), riskFlagged);
    }
}