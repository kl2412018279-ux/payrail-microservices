package com.payrail.ledger.repository;

import com.payrail.ledger.domain.LedgerEntry;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {
    List<LedgerEntry> findByTransferIdOrderByEntryTypeAsc(UUID transferId);
    List<LedgerEntry> findByWalletIdOrderByCreatedAtDesc(UUID walletId);
}