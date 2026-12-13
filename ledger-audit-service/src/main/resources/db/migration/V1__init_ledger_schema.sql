CREATE TABLE processed_events (
    event_id UUID PRIMARY KEY,
    topic VARCHAR(120) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE ledger_entries (
    id UUID PRIMARY KEY,
    journal_id UUID NOT NULL,
    transfer_id UUID NOT NULL,
    wallet_id UUID NOT NULL,
    entry_type VARCHAR(10) NOT NULL CHECK (entry_type IN ('DEBIT', 'CREDIT')),
    amount NUMERIC(19, 4) NOT NULL CHECK (amount > 0),
    currency VARCHAR(3) NOT NULL,
    reference VARCHAR(140),
    risk_flagged BOOLEAN NOT NULL DEFAULT FALSE,
    risk_reason VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_ledger_transfer ON ledger_entries (transfer_id);
CREATE INDEX idx_ledger_wallet ON ledger_entries (wallet_id, created_at DESC);