-- Application connections must use a non-owner role in deployed environments.
-- RLS is enabled now; later security configuration sets app.tenant_id per transaction.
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
CREATE POLICY source_event_tenant_isolation ON source_event USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY source_mapping_tenant_isolation ON source_member_mapping USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY gap_tenant_isolation ON care_gap USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY claim_tenant_isolation ON claim USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY outcome_tenant_isolation ON outcome USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY run_tenant_isolation ON ingestion_run USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
CREATE POLICY reject_tenant_isolation ON ingestion_reject USING (tenant_id = tidewater_current_tenant()) WITH CHECK (tenant_id = tidewater_current_tenant());
