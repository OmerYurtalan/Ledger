CREATE TABLE customers (
                           id          BIGSERIAL    PRIMARY KEY,
                           full_name   VARCHAR(150) NOT NULL,
                           email       VARCHAR(150) NOT NULL UNIQUE,
                           created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
                           updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE accounts (
                          id             BIGSERIAL     PRIMARY KEY,
                          customer_id    BIGINT        NOT NULL REFERENCES customers (id),
                          account_number VARCHAR(34)   NOT NULL UNIQUE,
                          currency       VARCHAR(3)    NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    balance        NUMERIC(19,4) NOT NULL DEFAULT 0 CHECK (balance >= 0),
    active         BOOLEAN       NOT NULL DEFAULT TRUE,
    version        BIGINT        NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_accounts_customer ON accounts (customer_id);

CREATE TABLE transactions (
                              id                   BIGSERIAL     PRIMARY KEY,
                              reference_no         UUID          NOT NULL UNIQUE,
                              idempotency_key      VARCHAR(64)   UNIQUE,
                              type                 VARCHAR(10)   NOT NULL CHECK (type IN ('DEPOSIT', 'WITHDRAW', 'TRANSFER')),
                              status               VARCHAR(10)   NOT NULL CHECK (status IN ('PENDING', 'SUCCESS', 'FAILED')),
                              source_account_id    BIGINT        REFERENCES accounts (id),
                              target_account_id    BIGINT        REFERENCES accounts (id),
                              amount               NUMERIC(19,4) NOT NULL CHECK (amount > 0),
                              currency             VARCHAR(3)    NOT NULL,
                              source_balance_after NUMERIC(19,4),
                              target_balance_after NUMERIC(19,4),
                              failure_reason       VARCHAR(255),
                              created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),

                              CONSTRAINT chk_tx_accounts CHECK (
                                  (type = 'DEPOSIT'  AND source_account_id IS NULL     AND target_account_id IS NOT NULL) OR
                                  (type = 'WITHDRAW' AND source_account_id IS NOT NULL AND target_account_id IS NULL) OR
                                  (type = 'TRANSFER' AND source_account_id IS NOT NULL AND target_account_id IS NOT NULL
                                      AND source_account_id <> target_account_id)
                                  ),
                              CONSTRAINT chk_tx_failure_reason CHECK ((status = 'FAILED') = (failure_reason IS NOT NULL))
);

-- Account history: (source OR target) + newest first
CREATE INDEX idx_tx_source_created ON transactions (source_account_id, created_at DESC);
CREATE INDEX idx_tx_target_created ON transactions (target_account_id, created_at DESC);
-- Reports: time-range scans per currency, and status statistics over a time range
CREATE INDEX idx_tx_currency_created ON transactions (currency, created_at);
CREATE INDEX idx_tx_created ON transactions (created_at);