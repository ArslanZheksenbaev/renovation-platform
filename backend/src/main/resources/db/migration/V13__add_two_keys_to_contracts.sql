ALTER TABLE contracts
    ADD COLUMN is_customer_ready BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN is_brigadier_ready BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN special_conditions TEXT;

-- Remove NOT NULL constraints from fields that are populated asynchronously
ALTER TABLE contracts
    ALTER COLUMN customer_full_name DROP NOT NULL,
    ALTER COLUMN customer_iin DROP NOT NULL,
    ALTER COLUMN customer_phone DROP NOT NULL,
    ALTER COLUMN customer_address DROP NOT NULL,
    ALTER COLUMN brigade_full_name DROP NOT NULL,
    ALTER COLUMN brigade_phone DROP NOT NULL,
    ALTER COLUMN work_description DROP NOT NULL,
    ALTER COLUMN work_address DROP NOT NULL,
    ALTER COLUMN work_city DROP NOT NULL,
    ALTER COLUMN total_amount DROP NOT NULL,
    ALTER COLUMN start_date DROP NOT NULL,
    ALTER COLUMN end_date DROP NOT NULL;
