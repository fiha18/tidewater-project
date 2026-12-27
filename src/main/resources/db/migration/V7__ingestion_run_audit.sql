ALTER TABLE ingestion_run
    ADD COLUMN file_names jsonb NOT NULL DEFAULT '[]',
    ADD COLUMN unmatched_claims integer NOT NULL DEFAULT 0;
