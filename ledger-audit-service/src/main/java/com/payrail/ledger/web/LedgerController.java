package com.payrail.ledger.web;

import com.payrail.ledger.domain.LedgerEntry;
import com.payrail.ledger.repository.LedgerEntryRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/ledger")
public class LedgerController {

    private final LedgerEntryRepository ledgerEntryRepository;

    public LedgerController(LedgerEntryRepository ledgerEntryRepository) {
        this.ledgerEntryRepository = ledgerEntryRepository;
    }

    @GetMapping("/transfers/{transferId}")
    public List<LedgerEntry> byTransfer(@PathVariable UUID transferId) {
        return ledgerEntryRepository.findByTransferIdOrderByEntryTypeAsc(transferId);
    }

    @GetMapping("/wallets/{walletId}")
    public List<LedgerEntry> byWallet(@PathVariable UUID walletId) {
        return ledgerEntryRepository.findByWalletIdOrderByCreatedAtDesc(walletId);
    }
}