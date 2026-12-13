package com.payrail.ledger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    private UUID id;

    @Column(name = "journal_id", nullable = false)
    private UUID journalId;

    @Column(name = "transfer_id", nullable = false)
    private UUID transferId;

    @Column(name = "wallet_id", nullable = false)
    private UUID walletId;

    @Column(name = "entry_type", nullable = false, length = 10)
    private String entryType;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(length = 140)
    private String reference;

    @Column(name = "risk_flagged", nullable = false)
    private boolean riskFlagged;

    @Column(name = "risk_reason", length = 255)
    private String riskReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected LedgerEntry() {
    }

    public LedgerEntry(
            UUID journalId,
            UUID transferId,
            UUID walletId,
            String entryType,
            BigDecimal amount,
            String currency,
            String reference,
            boolean riskFlagged,
            String riskReason) {
        this.id = UUID.randomUUID();
        this.journalId = journalId;
        this.transferId = transferId;
        this.walletId = walletId;
        this.entryType = entryType;
        this.amount = amount;
        this.currency = currency;
        this.reference = reference;
        this.riskFlagged = riskFlagged;
        this.riskReason = riskReason;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getJournalId() { return journalId; }
    public UUID getTransferId() { return transferId; }
    public UUID getWalletId() { return walletId; }
    public String getEntryType() { return entryType; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getReference() { return reference; }
    public boolean isRiskFlagged() { return riskFlagged; }
    public String getRiskReason() { return riskReason; }
    public Instant getCreatedAt() { return createdAt; }
}