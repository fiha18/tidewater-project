package com.tidewater.ingest.persistence;

import com.tidewater.persistence.MemberIngestFixture;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReplayPersistenceTest extends MemberIngestFixture {
    @Test
    void reorderedOldSnapshotAndClaimsPreserveNewerClosureAndLocalOutcome() {
        var original = bundle("2020-12-10", member("one", "A", "B"), "");
        ingest(tenant, original);
        var memberId = db.queryForObject("SELECT member_id FROM member WHERE tenant_id=?", UUID.class, tenant);
        business.outcome(tenant, memberId, "attempt", "wrong_number", Instant.parse("2020-12-17T10:00:00Z"));
        String first = claim("c1", "one", "A", "2020-12-14", "qualifying", true);
        String latest = claim("c2", "one", "A", "2020-12-16", "qualifying", true);
        ingest(tenant, bundle("2020-12-10", member("one", "A", "B"), first + "," + latest));
        var before = businessRows();
        Collections.reverse(original);
        ingest(tenant, original);
        ingest(tenant, bundle("2020-12-10", member("one", "A", "B"), latest + "," + first));

        assertThat(businessRows()).isEqualTo(before);
        assertThat(db.queryForObject("SELECT snapshot_date::text FROM care_gap WHERE tenant_id=? AND status='closed' ORDER BY snapshot_date DESC LIMIT 1",
                String.class, tenant)).isEqualTo("2020-12-16");
        assertThat(db.queryForObject("SELECT count(*) FROM ingestion_run WHERE tenant_id=?", Integer.class, tenant)).isEqualTo(4);
    }

    private List<List<Map<String, Object>>> businessRows() {
        return List.of(
                "SELECT member_id,source_member_key,facts,field_provenance,care_manager,risk_tier,last_contact_at,last_contact_outcome,contact_remediation,snapshot_date FROM member WHERE tenant_id=? ORDER BY member_id",
                "SELECT member_id,source_member_key,source_name FROM source_member_mapping WHERE tenant_id=? ORDER BY member_id",
                "SELECT event_fingerprint,event_time,source_name FROM source_event WHERE tenant_id=? ORDER BY event_fingerprint",
                "SELECT gap_id,member_id,measure_key,status,snapshot_date,provenance FROM care_gap WHERE tenant_id=? ORDER BY gap_id",
                "SELECT claim_id,external_claim_key,source_member_key,measure_key,service_date,claim_state,closes_gap FROM claim WHERE tenant_id=? ORDER BY external_claim_key",
                "SELECT outcome_id,member_id,idempotency_key,outcome_type,occurred_at,details FROM outcome WHERE tenant_id=? ORDER BY outcome_id")
                .stream().map(sql -> db.queryForList(sql, tenant))
                .toList();
    }
}
