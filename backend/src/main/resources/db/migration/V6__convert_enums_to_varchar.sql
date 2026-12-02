-- Convert all PostgreSQL custom enum columns to VARCHAR for JPA @Enumerated(EnumType.STRING) compatibility
-- Must drop partial indexes and defaults that reference enum types before ALTER TYPE

-- Drop partial index that references milestone_status enum
DROP INDEX IF EXISTS idx_milestones_auto_confirm;

-- Drop indexes on enum columns to avoid type conflicts
DROP INDEX IF EXISTS idx_orders_status;
DROP INDEX IF EXISTS idx_milestones_status;

-- users.role (no default)
ALTER TABLE users ALTER COLUMN role TYPE VARCHAR(20) USING role::TEXT;

-- orders.status
ALTER TABLE orders ALTER COLUMN status DROP DEFAULT;
ALTER TABLE orders ALTER COLUMN status TYPE VARCHAR(30) USING status::TEXT;
ALTER TABLE orders ALTER COLUMN status SET DEFAULT 'DRAFT';

-- milestones.status
ALTER TABLE milestones ALTER COLUMN status DROP DEFAULT;
ALTER TABLE milestones ALTER COLUMN status TYPE VARCHAR(20) USING status::TEXT;
ALTER TABLE milestones ALTER COLUMN status SET DEFAULT 'PENDING';

-- escrow_transactions.type (no default)
ALTER TABLE escrow_transactions ALTER COLUMN type TYPE VARCHAR(20) USING type::TEXT;

-- escrow_transactions.status
ALTER TABLE escrow_transactions ALTER COLUMN status DROP DEFAULT;
ALTER TABLE escrow_transactions ALTER COLUMN status TYPE VARCHAR(20) USING status::TEXT;
ALTER TABLE escrow_transactions ALTER COLUMN status SET DEFAULT 'PENDING';

-- disputes.status
ALTER TABLE disputes ALTER COLUMN status DROP DEFAULT;
ALTER TABLE disputes ALTER COLUMN status TYPE VARCHAR(20) USING status::TEXT;
ALTER TABLE disputes ALTER COLUMN status SET DEFAULT 'OPEN';

-- milestone_media.media_type (no default)
ALTER TABLE milestone_media ALTER COLUMN media_type TYPE VARCHAR(20) USING media_type::TEXT;

-- Recreate indexes on now-VARCHAR columns
CREATE INDEX idx_orders_status ON orders(status);
CREATE INDEX idx_milestones_status ON milestones(status);
CREATE INDEX idx_milestones_auto_confirm ON milestones(auto_confirm_at)
    WHERE status = 'SUBMITTED';

-- Drop the custom enum types (no longer needed)
DROP TYPE IF EXISTS user_role;
DROP TYPE IF EXISTS order_status;
DROP TYPE IF EXISTS milestone_status;
DROP TYPE IF EXISTS escrow_type;
DROP TYPE IF EXISTS escrow_status;
DROP TYPE IF EXISTS dispute_status;
DROP TYPE IF EXISTS media_type;
DROP TYPE IF EXISTS specialization;
