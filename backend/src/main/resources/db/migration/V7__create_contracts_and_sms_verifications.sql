-- V7: Contract generation and SMS verification tables
-- Supports AI-generated construction contracts with dual-party SMS signing

-- Contracts table
CREATE TABLE contracts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id UUID NOT NULL REFERENCES orders(id),

    -- Customer details
    customer_full_name VARCHAR(255) NOT NULL,
    customer_iin VARCHAR(12) NOT NULL,
    customer_phone VARCHAR(20) NOT NULL,
    customer_address TEXT NOT NULL,

    -- Brigade details
    brigade_full_name VARCHAR(255) NOT NULL,
    brigade_iin VARCHAR(12),
    brigade_phone VARCHAR(20) NOT NULL,
    brigade_company_name VARCHAR(255),

    -- Contract terms
    work_description TEXT NOT NULL,
    work_address TEXT NOT NULL,
    work_city VARCHAR(100) NOT NULL,
    total_amount BIGINT NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    warranty_months INTEGER DEFAULT 12,
    penalty_percent DECIMAL(5,2) DEFAULT 0.50,

    -- AI-generated text (bilingual: Russian + Kazakh)
    generated_text_ru TEXT,
    generated_text_kz TEXT,

    -- PDF storage
    pdf_url TEXT,
    pdf_key TEXT,

    -- Signing
    customer_signed_at TIMESTAMPTZ,
    brigade_signed_at TIMESTAMPTZ,
    status VARCHAR(30) DEFAULT 'DRAFT' NOT NULL,

    created_at TIMESTAMPTZ DEFAULT NOW(),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

-- SMS verification codes for contract signing
CREATE TABLE sms_verifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_id UUID NOT NULL REFERENCES contracts(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id),
    phone VARCHAR(20) NOT NULL,
    code_hash VARCHAR(255) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    verified_at TIMESTAMPTZ,
    attempts INTEGER DEFAULT 0,
    max_attempts INTEGER DEFAULT 3,
    created_at TIMESTAMPTZ DEFAULT NOW()
);

-- Indexes
CREATE INDEX idx_contracts_order ON contracts(order_id);
CREATE INDEX idx_contracts_status ON contracts(status);
CREATE INDEX idx_sms_verifications_contract ON sms_verifications(contract_id);
CREATE INDEX idx_sms_verifications_user ON sms_verifications(user_id);
CREATE INDEX idx_sms_verifications_expires ON sms_verifications(expires_at)
    WHERE verified_at IS NULL;
