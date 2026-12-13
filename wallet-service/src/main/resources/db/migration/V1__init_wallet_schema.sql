CREATE TABLE wallet_accounts (
    id UUID PRIMARY KEY,
    owner_name VARCHAR(120) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'MYR',
    balance NUMERIC(19, 4) NOT NULL CHECK (balance >= 0),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO wallet_accounts (id, owner_name, currency, balance, status, version)
VALUES
    ('11111111-1111-1111-1111-111111111111', 'Ahmad Razak', 'MYR', 5000.0000, 'ACTIVE', 0),
    ('22222222-2222-2222-2222-222222222222', 'Siti Nurhaliza', 'MYR', 1500.0000, 'ACTIVE', 0);