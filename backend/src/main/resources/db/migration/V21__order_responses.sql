-- V21: Brigade responses to published orders (TZ-4).
-- 1. orders: specializations (same text format as brigade_profiles.specializations), publication period, feed index.
-- 2. order_responses: a brigade's offer for a published order (agreement with the customer's split or its own split).

ALTER TABLE orders ADD COLUMN specializations TEXT DEFAULT '{}';
ALTER TABLE orders ADD COLUMN published_at TIMESTAMPTZ;
ALTER TABLE orders ADD COLUMN publication_expires_at TIMESTAMPTZ;

CREATE INDEX idx_orders_feed ON orders(city, published_at DESC) WHERE status = 'PUBLISHED';

CREATE TABLE order_responses (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id         UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    brigade_id       UUID NOT NULL REFERENCES users(id),
    base_revision    INT NOT NULL,
    -- the brigade's own split in the format of milestone_split_proposals.items; NULL = agrees with the customer's split
    items            JSONB,
    comment          TEXT,
    status           VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    decision_reason  TEXT,
    decided_at       TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ
);

-- One active response of a brigade per order
CREATE UNIQUE INDEX uq_order_responses_pending
    ON order_responses(order_id, brigade_id) WHERE status = 'PENDING';
CREATE INDEX idx_order_responses_order ON order_responses(order_id, status);
CREATE INDEX idx_order_responses_brigade ON order_responses(brigade_id, status, created_at DESC);
