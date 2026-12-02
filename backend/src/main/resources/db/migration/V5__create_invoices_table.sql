-- Create invoices table for Kaspi payment requests
CREATE TABLE invoices (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    milestone_id        UUID NOT NULL REFERENCES milestones(id),
    order_id            UUID NOT NULL REFERENCES orders(id),
    kaspi_invoice_id    VARCHAR(100) UNIQUE,
    amount              BIGINT NOT NULL,
    status              VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    expires_at          TIMESTAMPTZ NOT NULL,
    paid_at             TIMESTAMPTZ,
    created_at          TIMESTAMPTZ DEFAULT NOW(),
    updated_at          TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX idx_invoices_milestone_id ON invoices(milestone_id);
CREATE INDEX idx_invoices_kaspi_invoice_id ON invoices(kaspi_invoice_id);
CREATE INDEX idx_invoices_status ON invoices(status);
