package com.tidewater.claim;

import com.tidewater.claim.persistence.ClaimRepository;
import com.tidewater.ingest.domain.SourceClaim;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class ClaimReconciliationService {
    public record ReconciliationResult(int inserted, int closed, int unmatched, int informational) {}
    private final JdbcTemplate db;
    private final ClaimRepository claims;
    public ClaimReconciliationService(JdbcTemplate db) { this.db = db; this.claims = new ClaimRepository(db); }

    public ReconciliationResult reconcile(UUID tenantId, List<SourceClaim> sourceClaims, LocalDate measurementYearEnd) {
        int inserted = 0, closed = 0, unmatched = 0, informational = 0;
        LocalDate yearStart = measurementYearEnd.withDayOfYear(1);
        for (SourceClaim claim : sourceClaims) {
            UUID claimId = UUID.nameUUIDFromBytes((tenantId + "|" + claim.claimId()).getBytes(StandardCharsets.UTF_8));
            int before = db.queryForObject("SELECT count(*) FROM claim WHERE tenant_id=? AND external_claim_key=?", Integer.class, tenantId, claim.claimId());
            claims.upsert(tenantId, claim, claimId);
            inserted += before == 0 ? 1 : 0;
        }
        db.update("""
            UPDATE claim c SET member_id=m.member_id,
                claim_state=CASE WHEN c.closes_gap AND c.measure_key IS NOT NULL THEN 'qualifying' ELSE 'informational' END
            FROM source_member_mapping m
            WHERE c.tenant_id=? AND m.tenant_id=c.tenant_id AND m.source_name='quillon'
              AND m.source_member_key=c.source_member_key AND c.member_id IS NULL
            """, tenantId);
        closed = db.update("""
            UPDATE care_gap g SET status='closed',
                snapshot_date=(SELECT max(c.service_date) FROM claim c
                    WHERE c.tenant_id=g.tenant_id AND c.member_id=g.member_id AND c.measure_key=g.measure_key
                      AND c.claim_state='qualifying' AND c.closes_gap
                      AND c.service_date BETWEEN ? AND ?),
                provenance=jsonb_build_object('source','claim','eventTime',
                    (SELECT max(c.service_date)::text FROM claim c
                    WHERE c.tenant_id=g.tenant_id AND c.member_id=g.member_id AND c.measure_key=g.measure_key
                      AND c.claim_state='qualifying' AND c.closes_gap
                      AND c.service_date BETWEEN ? AND ?))
            WHERE g.tenant_id=? AND g.status IN ('open','closed')
              AND EXISTS (SELECT 1 FROM claim c
                WHERE c.tenant_id=g.tenant_id AND c.member_id=g.member_id AND c.measure_key=g.measure_key
                  AND c.claim_state='qualifying' AND c.closes_gap
                  AND c.service_date BETWEEN ? AND ?
                  AND c.service_date > COALESCE(g.snapshot_date, DATE '-infinity'))
            """, yearStart, measurementYearEnd, yearStart, measurementYearEnd,
                tenantId, yearStart, measurementYearEnd);
        unmatched = db.queryForObject("SELECT count(*) FROM claim WHERE tenant_id=? AND claim_state='unmatched'", Integer.class, tenantId);
        informational = db.queryForObject("SELECT count(*) FROM claim WHERE tenant_id=? AND claim_state='informational'", Integer.class, tenantId);
        return new ReconciliationResult(inserted, closed, unmatched, informational);
    }
}
