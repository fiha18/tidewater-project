-- Application connections must use a non-owner role in deployed environments.
-- Compose provisions tidewater_runtime and Flyway transfers ownership below.
ALTER TABLE tenant ENABLE ROW LEVEL SECURITY;
ALTER TABLE member ENABLE ROW LEVEL SECURITY;
ALTER TABLE source_event ENABLE ROW LEVEL SECURITY;
ALTER TABLE source_member_mapping ENABLE ROW LEVEL SECURITY;
ALTER TABLE care_gap ENABLE ROW LEVEL SECURITY;
ALTER TABLE claim ENABLE ROW LEVEL SECURITY;
ALTER TABLE outcome ENABLE ROW LEVEL SECURITY;
ALTER TABLE ingestion_run ENABLE ROW LEVEL SECURITY;
ALTER TABLE ingestion_reject ENABLE ROW LEVEL SECURITY;

CREATE OR REPLACE FUNCTION tidewater_current_tenant() RETURNS uuid
LANGUAGE sql STABLE AS $$ SELECT NULLIF(current_setting('app.tenant_id', true), '')::uuid $$;

CREATE POLICY member_tenant_isolation ON member USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY tenant_tenant_isolation ON tenant USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY source_event_tenant_isolation ON source_event USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY source_mapping_tenant_isolation ON source_member_mapping USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY gap_tenant_isolation ON care_gap USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY claim_tenant_isolation ON claim USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY outcome_tenant_isolation ON outcome USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY run_tenant_isolation ON ingestion_run USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY reject_tenant_isolation ON ingestion_reject USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'tidewater_owner') THEN
        ALTER TABLE tenant OWNER TO tidewater_owner;
        ALTER TABLE member OWNER TO tidewater_owner;
        ALTER TABLE source_event OWNER TO tidewater_owner;
        ALTER TABLE source_member_mapping OWNER TO tidewater_owner;
        ALTER TABLE care_gap OWNER TO tidewater_owner;
        ALTER TABLE claim OWNER TO tidewater_owner;
        ALTER TABLE outcome OWNER TO tidewater_owner;
        ALTER TABLE ingestion_run OWNER TO tidewater_owner;
        ALTER TABLE ingestion_reject OWNER TO tidewater_owner;
    END IF;
END $$;
