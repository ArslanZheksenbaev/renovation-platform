-- Convert PostgreSQL array columns to TEXT for JPA @Convert compatibility
-- The converters store arrays as comma-delimited strings like {val1,val2}

-- brigade_profiles
ALTER TABLE brigade_profiles ALTER COLUMN specializations TYPE TEXT USING specializations::TEXT;
ALTER TABLE brigade_profiles ALTER COLUMN portfolio_urls TYPE TEXT USING portfolio_urls::TEXT;
ALTER TABLE brigade_profiles ALTER COLUMN verification_doc_urls TYPE TEXT USING verification_doc_urls::TEXT;

-- Set defaults for TEXT columns
ALTER TABLE brigade_profiles ALTER COLUMN specializations SET DEFAULT '{}';
ALTER TABLE brigade_profiles ALTER COLUMN portfolio_urls SET DEFAULT '{}';
ALTER TABLE brigade_profiles ALTER COLUMN verification_doc_urls SET DEFAULT '{}';

-- disputes
ALTER TABLE disputes ALTER COLUMN evidence_urls TYPE TEXT USING evidence_urls::TEXT;
ALTER TABLE disputes ALTER COLUMN evidence_urls SET DEFAULT '{}';

-- dispute_messages
ALTER TABLE dispute_messages ALTER COLUMN attachment_urls TYPE TEXT USING attachment_urls::TEXT;
ALTER TABLE dispute_messages ALTER COLUMN attachment_urls SET DEFAULT '{}';
