-- V17: Milestone acceptance criteria, rework before dispute, dispute outcomes and the append-only journal (TZ-2).

-- 1. Acceptance criteria
CREATE TABLE milestone_criteria (
    id                       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    milestone_id             UUID NOT NULL REFERENCES milestones(id) ON DELETE CASCADE,
    text                     VARCHAR(300) NOT NULL,
    photo_required           BOOLEAN NOT NULL DEFAULT FALSE,
    result                   VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    comment                  TEXT,
    sort_order               INTEGER NOT NULL DEFAULT 0,
    state                    VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    proposed_text            VARCHAR(300),
    proposed_photo_required  BOOLEAN,
    created_at               TIMESTAMPTZ DEFAULT NOW(),
    updated_at               TIMESTAMPTZ DEFAULT NOW()
);
CREATE INDEX idx_milestone_criteria_milestone ON milestone_criteria (milestone_id, sort_order);

-- 2. Rework: REJECTED is replaced by REWORK
UPDATE milestones SET status = 'REWORK' WHERE status = 'REJECTED';
ALTER TABLE milestones ADD COLUMN rework_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE milestones ADD COLUMN rework_due_at TIMESTAMPTZ;
ALTER TABLE milestones ADD COLUMN rework_overdue_notified_at TIMESTAMPTZ;

-- 3. Photo evidence: link to criterion, file hash and EXIF date
ALTER TABLE milestone_media ADD COLUMN criterion_id UUID REFERENCES milestone_criteria(id) ON DELETE SET NULL;
ALTER TABLE milestone_media ADD COLUMN sha256 VARCHAR(64);
ALTER TABLE milestone_media ADD COLUMN exif_taken_at TIMESTAMPTZ;

-- 4. Dispute decision
ALTER TABLE disputes ADD COLUMN outcome VARCHAR(30);
ALTER TABLE disputes ADD COLUMN partial_amount NUMERIC(14,2);
ALTER TABLE disputes ADD COLUMN rework_due_at TIMESTAMPTZ;

CREATE TABLE dispute_criteria (
    dispute_id    UUID NOT NULL REFERENCES disputes(id) ON DELETE CASCADE,
    criterion_id  UUID NOT NULL REFERENCES milestone_criteria(id) ON DELETE CASCADE,
    PRIMARY KEY (dispute_id, criterion_id)
);

-- 5. Append-only journal. No ON DELETE CASCADE: a milestone with events cannot be deleted.
CREATE TABLE milestone_events (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    milestone_id  UUID NOT NULL REFERENCES milestones(id),
    actor_id      UUID,
    type          VARCHAR(50) NOT NULL,
    payload       JSONB,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_milestone_events_milestone ON milestone_events (milestone_id, created_at);

-- The trigger also stops the table owner (REVOKE alone does not: the owner can grant the rights back).
CREATE FUNCTION milestone_events_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'milestone_events is append-only: % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_milestone_events_no_update_delete
    BEFORE UPDATE OR DELETE ON milestone_events
    FOR EACH ROW EXECUTE FUNCTION milestone_events_append_only();

CREATE TRIGGER trg_milestone_events_no_truncate
    BEFORE TRUNCATE ON milestone_events
    FOR EACH STATEMENT EXECUTE FUNCTION milestone_events_append_only();

-- If a separate application role exists (migrations run as the owner), it only gets INSERT and SELECT.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'stroycheck_app') THEN
        REVOKE UPDATE, DELETE, TRUNCATE ON milestone_events FROM stroycheck_app;
        GRANT INSERT, SELECT ON milestone_events TO stroycheck_app;
    END IF;
END
$$;
