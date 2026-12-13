package com.payrail.wallet.web;

import com.payrail.wallet.domain.WalletAccount;
import com.payrail.wallet.service.WalletService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/wallets")
public class WalletController {

    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
    }

    public record CreateWalletRequest(
            @NotBlank String ownerName,
            @NotBlank @Size(min = 3, max = 3) String currency,
            @NotNull @DecimalMin("0.00") BigDecimal initialBalance) {}

    public record BalanceAdjustmentRequest(
            @NotNull @DecimalMin("0.01") BigDecimal amount) {}

    public record WalletResponse(
            UUID id,
            String ownerName,
            String currency,
            BigDecimal balance,
            String status,
            Long version,
            Instant updatedAt) {
        static WalletResponse from(WalletAccount w) {
            return new WalletResponse(
                    w.getId(), w.getOwnerName(), w.getCurrency(),
                    w.getBalance(), w.getStatus(), w.getVersion(), w.getUpdatedAt());
        }
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WalletResponse create(@Valid @RequestBody CreateWalletRequest req) {
        return WalletResponse.from(
                walletService.createWallet(req.ownerName(), req.currency().toUpperCase(), req.initialBalance()));
    }

    @GetMapping("/{walletId}")
    public WalletResponse get(@PathVariable UUID walletId) {
        return WalletResponse.from(walletService.getWallet(walletId));
    }

    @PostMapping("/{walletId}/debit")
    public WalletResponse debit(@PathVariable UUID walletId, @Valid @RequestBody BalanceAdjustmentRequest req) {
        return WalletResponse.from(walletService.debit(walletId, req.amount()));
    }

    @PostMapping("/{walletId}/credit")
    public WalletResponse credit(@PathVariable UUID walletId, @Valid @RequestBody BalanceAdjustmentRequest req) {
        return WalletResponse.from(walletService.credit(walletId, req.amount()));
    }
}