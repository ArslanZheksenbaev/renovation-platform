-- V9: Add version column to critical entities for optimistic locking
ALTER TABLE orders ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE milestones ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE contracts ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
