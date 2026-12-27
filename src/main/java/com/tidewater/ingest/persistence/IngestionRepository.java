package com.tidewater.ingest.persistence;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class IngestionRepository {
    private final JdbcTemplate db;
    public IngestionRepository(JdbcTemplate db) { this.db = db; }
    public void lockTenant(UUID tenantId) {
        db.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,0))", Object.class, tenantId.toString());
    }
    public void recordRun(UUID tenantId, UUID runId, int files, int records) {
        db.update("INSERT INTO ingestion_run(tenant_id,run_id,status,files_processed,records_received) VALUES (?,?,'started',?,?)", tenantId, runId, files, records);
    }
}
