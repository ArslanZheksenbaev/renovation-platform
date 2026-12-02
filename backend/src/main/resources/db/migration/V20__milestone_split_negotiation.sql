-- V20: Negotiation of the milestone split before the brigade accepts the order.
-- 1. orders.milestones_revision: grows every time the milestones are replaced; the brigade accepts the revision it saw.
-- 2. milestone_split_proposals: brigade's counter-proposal of milestone amounts / due dates.

ALTER TABLE orders ADD COLUMN milestones_revision INT NOT NULL DEFAULT 1;

CREATE TABLE milestone_split_proposals (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id         UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    author_id        UUID NOT NULL REFERENCES users(id),
    base_revision    INT NOT NULL,
    status           VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    items            JSONB NOT NULL,
    comment          TEXT,
    decision_reason  TEXT,
    decided_at       TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ
);

CREATE INDEX idx_split_proposals_order ON milestone_split_proposals(order_id, created_at DESC);

-- At most one proposal waits for the customer's decision
CREATE UNIQUE INDEX uq_split_proposals_pending
    ON milestone_split_proposals(order_id) WHERE status = 'PENDING';
