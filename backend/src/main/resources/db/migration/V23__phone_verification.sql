-- V23: phone verification and self-service phone change (TZ-6).

ALTER TABLE users ADD COLUMN phone_verified_at TIMESTAMPTZ;

CREATE TABLE phone_verifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    purpose VARCHAR(10) NOT NULL,
    phone VARCHAR(20) NOT NULL,
    old_phone VARCHAR(20),
    code_hash VARCHAR(255) NOT NULL,
    email_code_hash VARCHAR(255),
    attempts INT NOT NULL DEFAULT 0,
    max_attempts INT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    verified_at TIMESTAMPTZ,
    ip_address VARCHAR(45),
    user_agent VARCHAR(500),
    created_at TIMESTAMPTZ DEFAULT NOW(),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX idx_phone_verifications_user ON phone_verifications(user_id, created_at DESC);

-- Users who have already signed a contract by SMS on their current phone have proven they own it.
UPDATE users u SET phone_verified_at = s.verified_at
FROM (SELECT user_id, phone, MAX(verified_at) AS verified_at
      FROM sms_verifications WHERE verified_at IS NOT NULL
      GROUP BY user_id, phone) s
WHERE s.user_id = u.id AND s.phone = u.phone;
