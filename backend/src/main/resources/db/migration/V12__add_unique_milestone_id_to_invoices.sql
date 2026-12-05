-- Add unique constraint on milestone_id in invoices table
-- This prevents race conditions where duplicate invoices could be created for the same milestone
ALTER TABLE invoices ADD CONSTRAINT uk_invoices_milestone_id UNIQUE (milestone_id);
