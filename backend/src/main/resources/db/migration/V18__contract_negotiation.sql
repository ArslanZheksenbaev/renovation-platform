-- V18: Contract negotiation before signing (TZ-3, section 4).
-- Both parties edit a shared draft; every change creates a new revision and resets approvals.
-- The PDF is generated only when both parties approved the same revision; signatures are bound to it.

-- 1. Contract number, revision and immutable PDFs
CREATE SEQUENCE contract_number_seq START 1;

ALTER TABLE contracts ADD COLUMN number VARCHAR(30);
ALTER TABLE contracts ADD COLUMN revision INTEGER NOT NULL DEFAULT 1;
ALTER TABLE contracts ADD COLUMN pdf_revision INTEGER;
ALTER TABLE contracts ADD COLUMN pdf_sha256 VARCHAR(64);
ALTER TABLE contracts ADD COLUMN signed_pdf_key TEXT;
ALTER TABLE contracts ADD COLUMN signed_pdf_sha256 VARCHAR(64);

UPDATE contracts
SET number = 'SC-' || to_char(COALESCE(created_at, NOW()), 'YYYY') || '-'
             || lpad(nextval('contract_number_seq')::text, 6, '0');

ALTER TABLE contracts ALTER COLUMN number SET NOT NULL;
ALTER TABLE contracts ADD CONSTRAINT uq_contracts_number UNIQUE (number);

-- Existing generated contracts: the current PDF belongs to the current revision
UPDATE contracts SET pdf_revision = revision WHERE pdf_key IS NOT NULL;

-- 2. Append-only change history
CREATE TABLE contract_changes (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_id  UUID NOT NULL REFERENCES contracts(id),
    revision     INTEGER NOT NULL,
    author_id    UUID REFERENCES users(id),
    author_role  VARCHAR(20) NOT NULL,
    action       VARCHAR(20) NOT NULL,
    changes      JSONB,
    comment      TEXT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_contract_changes_contract ON contract_changes (contract_id, created_at);

CREATE OR REPLACE FUNCTION contract_changes_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'contract_changes is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_contract_changes_no_update
    BEFORE UPDATE OR DELETE ON contract_changes
    FOR EACH ROW EXECUTE FUNCTION contract_changes_append_only();

CREATE TRIGGER trg_contract_changes_no_truncate
    BEFORE TRUNCATE ON contract_changes
    FOR EACH STATEMENT EXECUTE FUNCTION contract_changes_append_only();

-- 3. Signature evidence: what exactly was signed and from where
ALTER TABLE sms_verifications ADD COLUMN contract_revision INTEGER;
ALTER TABLE sms_verifications ADD COLUMN document_sha256 VARCHAR(64);
ALTER TABLE sms_verifications ADD COLUMN ip_address VARCHAR(45);
ALTER TABLE sms_verifications ADD COLUMN user_agent VARCHAR(500);
