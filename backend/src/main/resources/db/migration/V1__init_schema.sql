-- StroyCheck KZ — Initial Schema
-- All monetary amounts stored as BIGINT (tenge, whole numbers)

-- Custom enum types
CREATE TYPE user_role AS ENUM ('CUSTOMER', 'BRIGADE', 'ADMIN');
CREATE TYPE order_status AS ENUM (
    'DRAFT', 'PENDING_BRIGADE', 'ACTIVE', 'IN_PROGRESS',
    'DISPUTED', 'COMPLETED', 'CANCELLED'
);
CREATE TYPE milestone_status AS ENUM (
    'PENDING', 'SUBMITTED', 'CONFIRMED', 'DISPUTED', 'REJECTED'
);
CREATE TYPE escrow_type AS ENUM ('DEPOSIT', 'RELEASE', 'FREEZE', 'REFUND');
CREATE TYPE escrow_status AS ENUM ('PENDING', 'COMPLETED', 'FAILED');
CREATE TYPE dispute_status AS ENUM (
    'OPEN', 'NEGOTIATING', 'MODERATING', 'RESOLVED', 'CLOSED'
);
CREATE TYPE specialization AS ENUM (
    'GENERAL', 'ELECTRICAL', 'PLUMBING', 'TILING',
    'PAINTING', 'ROOFING', 'FOUNDATION', 'FINISHING'
);
CREATE TYPE media_type AS ENUM ('PHOTO', 'VIDEO', 'DOCUMENT');

-- Users
CREATE TABLE users (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email           VARCHAR(255) UNIQUE NOT NULL,
    phone           VARCHAR(20) UNIQUE NOT NULL,
    password_hash   VARCHAR(255) NOT NULL,
    role            user_role NOT NULL,
    full_name       VARCHAR(255) NOT NULL,
    city            VARCHAR(100),
    iin             VARCHAR(12),
    avatar_url      TEXT,
    is_active       BOOLEAN DEFAULT true,
    is_email_verified BOOLEAN DEFAULT false,
    created_at      TIMESTAMPTZ DEFAULT NOW(),
    updated_at      TIMESTAMPTZ DEFAULT NOW()
);

-- Brigade profiles
CREATE TABLE brigade_profiles (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    description             TEXT,
    experience_years        INTEGER,
    specializations         specialization[] DEFAULT '{}',
    portfolio_urls          TEXT[] DEFAULT '{}',
    verification_doc_urls   TEXT[] DEFAULT '{}',
    is_verified             BOOLEAN DEFAULT false,
    verified_at             TIMESTAMPTZ,
    verified_by             UUID REFERENCES users(id),
    rating                  DECIMAL(3,2) DEFAULT 0.00,
    total_orders            INTEGER DEFAULT 0,
    total_earned            BIGINT DEFAULT 0,
    created_at              TIMESTAMPTZ DEFAULT NOW(),
    updated_at              TIMESTAMPTZ DEFAULT NOW(),
    UNIQUE(user_id)
);

-- Orders
CREATE TABLE orders (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id         UUID NOT NULL REFERENCES users(id),
    brigade_id          UUID REFERENCES users(id),
    title               VARCHAR(500) NOT NULL,
    description         TEXT,
    address             TEXT NOT NULL,
    city                VARCHAR(100) NOT NULL,
    total_amount        BIGINT NOT NULL,
    escrow_amount       BIGINT DEFAULT 0,
    status              order_status DEFAULT 'DRAFT',
    contract_url        TEXT,
    started_at          TIMESTAMPTZ,
    completed_at        TIMESTAMPTZ,
    cancelled_at        TIMESTAMPTZ,
    cancellation_reason TEXT,
    created_at          TIMESTAMPTZ DEFAULT NOW(),
    updated_at          TIMESTAMPTZ DEFAULT NOW()
);

-- Milestones (contract stages)
CREATE TABLE milestones (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id            UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    title               VARCHAR(500) NOT NULL,
    description         TEXT,
    amount              BIGINT NOT NULL,
    percent_of_total    DECIMAL(5,2),
    sort_order          INTEGER NOT NULL DEFAULT 0,
    status              milestone_status DEFAULT 'PENDING',
    due_date            DATE,
    submitted_at        TIMESTAMPTZ,
    confirmed_at        TIMESTAMPTZ,
    auto_confirm_at     TIMESTAMPTZ,
    created_at          TIMESTAMPTZ DEFAULT NOW(),
    updated_at          TIMESTAMPTZ DEFAULT NOW()
);

-- Milestone media files
CREATE TABLE milestone_media (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    milestone_id    UUID NOT NULL REFERENCES milestones(id) ON DELETE CASCADE,
    uploaded_by     UUID NOT NULL REFERENCES users(id),
    file_url        TEXT NOT NULL,
    file_key        TEXT NOT NULL,
    media_type      media_type NOT NULL,
    file_size_bytes BIGINT,
    created_at      TIMESTAMPTZ DEFAULT NOW()
);

-- Escrow transactions
CREATE TABLE escrow_transactions (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id                UUID NOT NULL REFERENCES orders(id),
    milestone_id            UUID REFERENCES milestones(id),
    type                    escrow_type NOT NULL,
    amount                  BIGINT NOT NULL,
    status                  escrow_status DEFAULT 'PENDING',
    idempotency_key         VARCHAR(255) UNIQUE NOT NULL,
    kaspi_transaction_id    VARCHAR(255),
    error_message           TEXT,
    processed_at            TIMESTAMPTZ,
    created_at              TIMESTAMPTZ DEFAULT NOW()
);

-- Disputes
CREATE TABLE disputes (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id            UUID NOT NULL REFERENCES orders(id),
    milestone_id        UUID NOT NULL REFERENCES milestones(id),
    raised_by           UUID NOT NULL REFERENCES users(id),
    description         TEXT NOT NULL,
    evidence_urls       TEXT[] DEFAULT '{}',
    status              dispute_status DEFAULT 'OPEN',
    resolution_notes    TEXT,
    resolved_by         UUID REFERENCES users(id),
    resolved_at         TIMESTAMPTZ,
    created_at          TIMESTAMPTZ DEFAULT NOW(),
    updated_at          TIMESTAMPTZ DEFAULT NOW()
);

-- Dispute messages
CREATE TABLE dispute_messages (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    dispute_id          UUID NOT NULL REFERENCES disputes(id) ON DELETE CASCADE,
    sender_id           UUID NOT NULL REFERENCES users(id),
    content             TEXT NOT NULL,
    attachment_urls     TEXT[] DEFAULT '{}',
    created_at          TIMESTAMPTZ DEFAULT NOW()
);

-- Reviews
CREATE TABLE reviews (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id        UUID NOT NULL REFERENCES orders(id),
    reviewer_id     UUID NOT NULL REFERENCES users(id),
    reviewee_id     UUID NOT NULL REFERENCES users(id),
    rating          SMALLINT NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment         TEXT,
    created_at      TIMESTAMPTZ DEFAULT NOW(),
    UNIQUE(order_id, reviewer_id)
);

-- Refresh tokens
CREATE TABLE refresh_tokens (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash      VARCHAR(255) NOT NULL UNIQUE,
    expires_at      TIMESTAMPTZ NOT NULL,
    revoked_at      TIMESTAMPTZ,
    device_info     TEXT,
    created_at      TIMESTAMPTZ DEFAULT NOW()
);
