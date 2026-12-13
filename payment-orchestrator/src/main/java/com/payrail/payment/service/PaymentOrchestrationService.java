package com.payrail.payment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payrail.payment.domain.PaymentTransfer;
import com.payrail.payment.repository.PaymentTransferRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
public class PaymentOrchestrationService {

    private static final Logger log = LoggerFactory.getLogger(PaymentOrchestrationService.class);
    private static final String RESP_PREFIX = "payrail:idempotency:resp:";
    private static final String LOCK_PREFIX = "payrail:idempotency:lock:";

    private final PaymentTransferRepository transferRepository;
    private final PaymentPersistenceService persistenceService;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final RestClient walletClient;

    public PaymentOrchestrationService(
            PaymentTransferRepository transferRepository,
            PaymentPersistenceService persistenceService,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            RestClient.Builder restClientBuilder,
            @Value("${payrail.wallet-service.url}") String walletServiceUrl) {
        this.transferRepository = transferRepository;
        this.persistenceService = persistenceService;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.walletClient = restClientBuilder.baseUrl(walletServiceUrl).build();
    }

    public record TransferCommand(
            UUID sourceWalletId,
            UUID destinationWalletId,
            BigDecimal amount,
            String currency,
            String reference) {}

    public record TransferResult(
            UUID transferId,
            String idempotencyKey,
            UUID sourceWalletId,
            UUID destinationWalletId,
            BigDecimal amount,
            String currency,
            String reference,
            String status,
            String failureReason,
            boolean replayedFromIdempotencyCache,
            Instant createdAt) {
        static TransferResult from(PaymentTransfer t, boolean replayed) {
            return new TransferResult(
                    t.getId(), t.getIdempotencyKey(), t.getSourceWalletId(),
                    t.getDestinationWalletId(), t.getAmount(), t.getCurrency(),
                    t.getReference(), t.getStatus(), t.getFailureReason(),
                    replayed, t.getCreatedAt());
        }
    }

    public static class DuplicateInFlightException extends RuntimeException {
        public DuplicateInFlightException(String key) {
            super("A transfer with X-Idempotency-Key '" + key + "' is currently being processed.");
        }
    }

    public static class TransferRejectedException extends RuntimeException {
        private final HttpStatus status;
        public TransferRejectedException(HttpStatus status, String message) {
            super(message);
            this.status = status;
        }
        public HttpStatus getStatus() { return status; }
    }

    public TransferResult getTransfer(UUID transferId) {
        PaymentTransfer transfer = transferRepository.findById(transferId)
                .orElseThrow(() -> new NoSuchElementException("Transfer not found: " + transferId));
        return TransferResult.from(transfer, false);
    }

    public TransferResult executeTransfer(String idempotencyKey, TransferCommand cmd) {
        if (cmd.sourceWalletId().equals(cmd.destinationWalletId())) {
            throw new TransferRejectedException(HttpStatus.BAD_REQUEST, "Source and destination wallets must differ.");
        }

        // 1. Fast-path Redis idempotency lookup
        TransferResult cached = readCachedResponse(idempotencyKey);
        if (cached != null) {
            return withReplayedFlag(cached);
        }

        // 2. Database idempotency fallback
        Optional<PaymentTransfer> existing = transferRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            TransferResult result = TransferResult.from(existing.get(), true);
            cacheResponse(idempotencyKey, result);
            return result;
        }

        // 3. Acquire distributed Redis lock to prevent concurrent duplicate execution
        String lockKey = LOCK_PREFIX + idempotencyKey;
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, "LOCKED", Duration.ofSeconds(30));
        if (Boolean.FALSE.equals(acquired)) {
            throw new DuplicateInFlightException(idempotencyKey);
        }

        try {
            UUID transferId = UUID.randomUUID();
            String currency = cmd.currency().toUpperCase();

            // Step A: Debit source wallet
            try {
                walletClient.post()
                        .uri("/api/v1/wallets/{id}/debit", cmd.sourceWalletId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("amount", cmd.amount()))
                        .retrieve()
                        .toBodilessEntity();
            } catch (RestClientResponseException ex) {
                HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
                if (status == null) status = HttpStatus.UNPROCESSABLE_ENTITY;
                PaymentTransfer failed = new PaymentTransfer(
                        transferId, idempotencyKey, cmd.sourceWalletId(), cmd.destinationWalletId(),
                        cmd.amount(), currency, cmd.reference(), "FAILED", "Source debit rejected: " + status);
                persistenceService.saveFailedTransfer(failed);
                cacheResponse(idempotencyKey, TransferResult.from(failed, false));
                throw new TransferRejectedException(status, "Source wallet debit rejected: " + ex.getResponseBodyAsString());
            }

            // Step B: Credit destination wallet (with compensating refund on failure)
            try {
                walletClient.post()
                        .uri("/api/v1/wallets/{id}/credit", cmd.destinationWalletId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("amount", cmd.amount()))
                        .retrieve()
                        .toBodilessEntity();
            } catch (RestClientResponseException ex) {
                log.error("Destination credit failed for transfer {}; compensating source wallet", transferId);
                compensateSourceWallet(cmd.sourceWalletId(), cmd.amount());
                PaymentTransfer compensated = new PaymentTransfer(
                        transferId, idempotencyKey, cmd.sourceWalletId(), cmd.destinationWalletId(),
                        cmd.amount(), currency, cmd.reference(), "COMPENSATED_FAILED",
                        "Destination credit failed; source wallet refunded.");
                persistenceService.saveFailedTransfer(compensated);
                cacheResponse(idempotencyKey, TransferResult.from(compensated, false));
                throw new TransferRejectedException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "Destination wallet credit failed; source wallet has been refunded.");
            }

            // Step C: Atomically persist SETTLED transfer + Transactional Outbox event
            PaymentTransfer settled = new PaymentTransfer(
                    transferId, idempotencyKey, cmd.sourceWalletId(), cmd.destinationWalletId(),
                    cmd.amount(), currency, cmd.reference(), "SETTLED", null);
            PaymentTransfer saved = persistenceService.saveSettledTransferWithOutbox(settled);

            TransferResult result = TransferResult.from(saved, false);
            cacheResponse(idempotencyKey, result);
            return result;
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    private void compensateSourceWallet(UUID sourceWalletId, BigDecimal amount) {
        walletClient.post()
                .uri("/api/v1/wallets/{id}/credit", sourceWalletId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amount))
                .retrieve()
                .toBodilessEntity();
    }

    private TransferResult readCachedResponse(String idempotencyKey) {
        String raw = redisTemplate.opsForValue().get(RESP_PREFIX + idempotencyKey);
        if (raw == null) return null;
        try {
            return objectMapper.readValue(raw, TransferResult.class);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private void cacheResponse(String idempotencyKey, TransferResult result) {
        try {
            redisTemplate.opsForValue().set(
                    RESP_PREFIX + idempotencyKey,
                    objectMapper.writeValueAsString(result),
                    Duration.ofHours(24));
        } catch (JsonProcessingException ignored) {
        }
    }

    private TransferResult withReplayedFlag(TransferResult r) {
        return new TransferResult(
                r.transferId(), r.idempotencyKey(), r.sourceWalletId(), r.destinationWalletId(),
                r.amount(), r.currency(), r.reference(), r.status(), r.failureReason(),
                true, r.createdAt());
    }
}