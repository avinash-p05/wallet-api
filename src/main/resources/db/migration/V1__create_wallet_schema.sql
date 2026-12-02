-- All money is stored as BIGINT paise. Never floats.

CREATE TABLE accounts (
    id            UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_name    VARCHAR(100) NOT NULL,
    balance_paise BIGINT       NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- Last line of defence: even if application code had a bug, the
    -- database refuses to store a negative balance.
    CONSTRAINT accounts_balance_non_negative CHECK (balance_paise >= 0)
);

CREATE TABLE transfers (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    from_account_id UUID        NOT NULL REFERENCES accounts (id),
    to_account_id   UUID        NOT NULL REFERENCES accounts (id),
    amount_paise    BIGINT      NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT transfers_amount_positive CHECK (amount_paise > 0),
    CONSTRAINT transfers_distinct_accounts CHECK (from_account_id <> to_account_id)
);

-- Append-only ledger. For every account, balance_paise must equal
-- SUM(amount_paise) of its entries; the tests assert this invariant.
CREATE TABLE ledger_entries (
    id           BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_id   UUID        NOT NULL REFERENCES accounts (id),
    entry_type   VARCHAR(20) NOT NULL,
    amount_paise BIGINT      NOT NULL, -- signed: + credit, - debit
    transfer_id  UUID        REFERENCES transfers (id),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ledger_entry_type_valid CHECK (entry_type IN ('DEPOSIT', 'TRANSFER_IN', 'TRANSFER_OUT')),
    CONSTRAINT ledger_amount_non_zero CHECK (amount_paise <> 0)
);

CREATE INDEX ledger_entries_account_id_idx ON ledger_entries (account_id);

-- Stored outcome of requests carrying an Idempotency-Key header.
CREATE TABLE idempotency_keys (
    idempotency_key VARCHAR(255) PRIMARY KEY,
    request_hash    CHAR(64)     NOT NULL,
    response_status INT,
    response_body   TEXT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
