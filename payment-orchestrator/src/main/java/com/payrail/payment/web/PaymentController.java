package com.payrail.payment.web;

import com.payrail.payment.service.PaymentOrchestrationService;
import com.payrail.payment.service.PaymentOrchestrationService.DuplicateInFlightException;
import com.payrail.payment.service.PaymentOrchestrationService.TransferCommand;
import com.payrail.payment.service.PaymentOrchestrationService.TransferRejectedException;
import com.payrail.payment.service.PaymentOrchestrationService.TransferResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.net.URI;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final PaymentOrchestrationService orchestrationService;

    public PaymentController(PaymentOrchestrationService orchestrationService) {
        this.orchestrationService = orchestrationService;
    }

    public record CreateTransferRequest(
            @NotNull UUID sourceWalletId,
            @NotNull UUID destinationWalletId,
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            @NotBlank @Size(min = 3, max = 3) String currency,
            @Size(max = 140) String reference) {}

    @PostMapping("/transfer")
    public ResponseEntity<TransferResult> transfer(
            @RequestHeader("X-Idempotency-Key") @NotBlank String idempotencyKey,
            @Valid @RequestBody CreateTransferRequest req) {
        TransferResult result = orchestrationService.executeTransfer(
                idempotencyKey.trim(),
                new TransferCommand(
                        req.sourceWalletId(),
                        req.destinationWalletId(),
                        req.amount(),
                        req.currency(),
                        req.reference()));
        HttpStatus code = result.replayedFromIdempotencyCache() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(code).body(result);
    }

    @GetMapping("/{transferId}")
    public TransferResult getTransfer(@PathVariable UUID transferId) {
        return orchestrationService.getTransfer(transferId);
    }

    @RestControllerAdvice
    static class PaymentExceptionHandler {

        @ExceptionHandler(DuplicateInFlightException.class)
        public ProblemDetail handleInFlight(DuplicateInFlightException ex) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
            pd.setType(URI.create("https://payrail.dev/errors/idempotency-conflict"));
            return pd;
        }

        @ExceptionHandler(TransferRejectedException.class)
        public ProblemDetail handleRejected(TransferRejectedException ex) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
            pd.setType(URI.create("https://payrail.dev/errors/transfer-rejected"));
            return pd;
        }

        @ExceptionHandler(NoSuchElementException.class)
        public ProblemDetail handleNotFound(NoSuchElementException ex) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
            pd.setType(URI.create("https://payrail.dev/errors/transfer-not-found"));
            return pd;
        }
    }
}