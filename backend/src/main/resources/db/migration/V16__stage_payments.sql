-- V16: Direct stage payments (TZ-1). The platform records payment facts instead of holding money.
-- escrow_transactions, invoices and webhook_logs are kept untouched (ESCROW mode).

CREATE TABLE stage_payments (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    milestone_id            UUID NOT NULL UNIQUE REFERENCES milestones(id) ON DELETE CASCADE,
    amount                  NUMERIC(14,2) NOT NULL CHECK (amount >= 0),
    status                  VARCHAR(20) NOT NULL DEFAULT 'NOT_DUE',
    method                  VARCHAR(20),
    receipt_key             VARCHAR(500),
    due_at                  TIMESTAMPTZ,
    marked_paid_at          TIMESTAMPTZ,
    confirmed_at            TIMESTAMPTZ,
    auto_confirm_at         TIMESTAMPTZ,
    auto_confirm_warned_at  TIMESTAMPTZ,
    confirmed_by            VARCHAR(20),
    last_reminded_at        TIMESTAMPTZ,
    version                 BIGINT NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ DEFAULT NOW(),
    updated_at              TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX idx_stage_payments_status_due_at ON stage_payments (status, due_at);
CREATE INDEX idx_stage_payments_status_auto_confirm_at ON stage_payments (status, auto_confirm_at);

-- Brigade requisites for direct payments
ALTER TABLE brigade_profiles ADD COLUMN kaspi_phone VARCHAR(20);
ALTER TABLE brigade_profiles ADD COLUMN iban VARCHAR(34);

-- Dispute type: MILESTONE (work quality) or PAYMENT (money did not arrive)
ALTER TABLE disputes ADD COLUMN dispute_type VARCHAR(20) NOT NULL DEFAULT 'MILESTONE';

-- Backfill payments for existing milestones:
--   confirmed milestone of a COMPLETED order -> CONFIRMED (otherwise the order would look unfinished)
--   confirmed milestone of any other order    -> DUE
--   everything else                           -> NOT_DUE
INSERT INTO stage_payments (milestone_id, amount, status, due_at, confirmed_at, confirmed_by)
SELECT m.id,
       m.amount,
       CASE
           WHEN m.status = 'CONFIRMED' AND o.status = 'COMPLETED' THEN 'CONFIRMED'
           WHEN m.status = 'CONFIRMED' THEN 'DUE'
           ELSE 'NOT_DUE'
       END,
       CASE WHEN m.status = 'CONFIRMED' THEN COALESCE(m.confirmed_at, NOW()) END,
       CASE WHEN m.status = 'CONFIRMED' AND o.status = 'COMPLETED' THEN COALESCE(o.completed_at, m.confirmed_at, NOW()) END,
       CASE WHEN m.status = 'CONFIRMED' AND o.status = 'COMPLETED' THEN 'MIGRATION' END
FROM milestones m
JOIN orders o ON o.id = m.order_id;
