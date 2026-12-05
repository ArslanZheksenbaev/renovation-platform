-- V19: Acts of completed work per milestone (TZ-3, section 6).
-- One act per milestone, generated once after the milestone is CONFIRMED; a generated act is never changed.

CREATE TABLE milestone_acts (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    milestone_id       UUID NOT NULL UNIQUE REFERENCES milestones(id),
    number             VARCHAR(40) NOT NULL,
    acceptance_method  VARCHAR(20) NOT NULL,
    pdf_key            TEXT NOT NULL,
    sha256             VARCHAR(64) NOT NULL,
    generated_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE OR REPLACE FUNCTION milestone_acts_immutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'milestone_acts is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_milestone_acts_no_update
    BEFORE UPDATE OR DELETE ON milestone_acts
    FOR EACH ROW EXECUTE FUNCTION milestone_acts_immutable();

CREATE TRIGGER trg_milestone_acts_no_truncate
    BEFORE TRUNCATE ON milestone_acts
    FOR EACH STATEMENT EXECUTE FUNCTION milestone_acts_immutable();
