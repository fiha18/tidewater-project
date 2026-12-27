package com.tidewater.claim.persistence;

import com.tidewater.ingest.domain.SourceClaim;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class ClaimRepository {
    private final JdbcTemplate db;
    public ClaimRepository(JdbcTemplate db) { this.db = db; }
    public void upsert(UUID tenantId, SourceClaim claim, UUID claimId) {
        db.update("""
            INSERT INTO claim(tenant_id,claim_id,source_member_key,external_claim_key,measure_key,service_date,received_date,claim_state,closes_gap)
            VALUES (?,?,?,?,?,?,?, 'unmatched',?) ON CONFLICT (tenant_id,external_claim_key) DO NOTHING
            """, tenantId, claimId, claim.memberId(), claim.claimId(), claim.measureKey(), claim.serviceDate(), claim.receivedDate(), claim.closesGap());
    }
    public List<String> states(UUID tenantId) {
        return db.queryForList("SELECT claim_state FROM claim WHERE tenant_id=? ORDER BY external_claim_key", String.class, tenantId);
    }
}
