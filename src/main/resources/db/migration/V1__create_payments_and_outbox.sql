CREATE TABLE payments (
    id               UUID PRIMARY KEY,
    merchant_id      VARCHAR(64)  NOT NULL,
    amount_minor     BIGINT       NOT NULL CHECK (amount_minor > 0),
    authorized_minor BIGINT       NOT NULL DEFAULT 0 CHECK (authorized_minor >= 0),
    captured_minor   BIGINT       NOT NULL DEFAULT 0 CHECK (captured_minor >= 0),
    refunded_minor   BIGINT       NOT NULL DEFAULT 0 CHECK (refunded_minor >= 0),
    currency         VARCHAR(3)   NOT NULL,
    status           VARCHAR(32)  NOT NULL,
    idempotency_key  VARCHAR(128) NOT NULL,
    request_hash     VARCHAR(64)  NOT NULL,
    failure_reason   VARCHAR(255),
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_payments_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT ck_payments_captured_le_authorized CHECK (captured_minor <= authorized_minor),
    CONSTRAINT ck_payments_refunded_le_captured CHECK (refunded_minor <= captured_minor)
);

CREATE INDEX idx_payments_merchant_status ON payments (merchant_id, status);
CREATE INDEX idx_payments_created_at ON payments (created_at DESC);

CREATE TABLE outbox_events (
    id             UUID PRIMARY KEY,
    aggregate_type VARCHAR(64)  NOT NULL,
    aggregate_id   UUID         NOT NULL,
    event_type     VARCHAR(64)  NOT NULL,
    payload        TEXT         NOT NULL,
    attempts       INT          NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL,
    published_at   TIMESTAMPTZ
);

CREATE INDEX idx_outbox_unpublished ON outbox_events (created_at)
    WHERE published_at IS NULL;
