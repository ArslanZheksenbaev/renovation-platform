CREATE TABLE kaspi_webhook_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    kaspi_invoice_id VARCHAR(50) NOT NULL,
    payload_json TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    processed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_kaspi_webhook_logs_invoice_id ON kaspi_webhook_logs(kaspi_invoice_id);
CREATE INDEX idx_kaspi_webhook_logs_status ON kaspi_webhook_logs(status);
