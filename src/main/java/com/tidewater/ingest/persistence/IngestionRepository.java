package com.tidewater.ingest.persistence;

import com.tidewater.ingest.IngestionResult;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class IngestionRepository {
    private final JdbcTemplate db;
    public IngestionRepository(JdbcTemplate db) { this.db = db; }
    public void lockTenant(UUID tenantId) {
        db.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,0))", Object.class, tenantId.toString());
    }
    public void recordRun(UUID tenantId, UUID runId, int files, int records) {
        insertRun(tenantId, runId, files, records, "[]");
    }

    private void insertRun(UUID tenant, UUID run, int files, int records, String safeFileNamesJson) {
        db.update("""
                INSERT INTO ingestion_run(tenant_id,run_id,status,files_processed,records_received,file_names)
                VALUES (?,?,'started',?,?,?::jsonb)
                """, tenant, run, files, records, safeFileNamesJson);
    }

    public void start(UUID tenant, UUID run, int files, String safeFileNamesJson) {
        db.update("INSERT INTO tenant(tenant_id,tenant_key,display_name) VALUES (?,?,?) ON CONFLICT DO NOTHING",
                tenant, tenant.toString(), "Tenant");
        insertRun(tenant, run, files, 0, safeFileNamesJson);
    }

    public void finish(UUID tenant, IngestionResult result) {
        for (String reason : result.rejectReasons()) {
            db.update("INSERT INTO ingestion_reject(tenant_id,reject_id,run_id,reason_code) VALUES (?,?,?,?)",
                    tenant, UUID.randomUUID(), result.runId(), reason);
        }
        db.update("""
                UPDATE ingestion_run SET status=?,completed_at=clock_timestamp(),records_received=?,inserted_count=?,updated_count=?,
                    unchanged_count=?,rejected_count=?,ambiguous_count=?,unmatched_claims=?
                WHERE tenant_id=? AND run_id=?
                """, result.status(), result.recordsReceived(), result.insertedCount(), result.updatedCount(), result.unchangedCount(),
                result.rejectedCount(), result.ambiguousCount(), result.unmatchedClaims(), tenant, result.runId());
    }
}
