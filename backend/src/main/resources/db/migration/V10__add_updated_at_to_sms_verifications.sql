-- V10: Add updated_at column to sms_verifications for BaseEntity auditing compatibility
ALTER TABLE sms_verifications ADD COLUMN updated_at TIMESTAMPTZ DEFAULT NOW();
