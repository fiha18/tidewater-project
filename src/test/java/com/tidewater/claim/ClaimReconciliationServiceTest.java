package com.tidewater.claim;

import com.tidewater.persistence.MemberIngestFixture;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClaimReconciliationServiceTest extends MemberIngestFixture {
    @Test
    void onlyExplicitNewerEvidenceInsideTheMeasurementYearClosesAMatchingGap() {
        String members = member("one", "A", "B", "C", "D", "E", "F");
        String qualifying = claim("1", "one", "A", "2027-12-31", "qualifying", true);
        String claims = String.join(",", qualifying, qualifying,
                claim("2", "one", "B", "2027-12-30", "informational", false),
                claim("3", "one", "C", "2027-12-30", "qualifying", false),
                claim("4", "one", "D", "2028-01-01", "qualifying", true),
                claim("5", "one", "E", "2027-12-10", "qualifying", true),
                claim("6", "one", "F", "2027-12-09", "qualifying", true));
        ingest(tenant, bundle("2027-12-10", members, claims));

        assertThat(db.queryForList("SELECT measure_key FROM care_gap WHERE tenant_id=? AND status='closed'",
                String.class, tenant)).containsExactly("A");
        assertThat(db.queryForObject("SELECT count(*) FROM claim WHERE tenant_id=?", Integer.class, tenant)).isEqualTo(6);
        assertThat(db.queryForObject("SELECT claim_state FROM claim WHERE tenant_id=? AND external_claim_key='2'",
                String.class, tenant)).isEqualTo("informational");
    }

    @Test
    void missingMemberAndMeasureAreRetainedAndRetriedOnlyWithinTheirTenant() {
        String claims = String.join(",",
                claim("1", "missing", "A", "2026-12-16", "qualifying", true),
                claim("2", "one", "B", "2026-12-16", "qualifying", true));
        var other = UUID.randomUUID();
        ingest(other, bundle("2026-12-10", member("missing", "A"), ""));
        ingest(tenant, bundle("2026-12-10", member("one", "A"), claims));
        assertThat(db.queryForList("SELECT claim_state FROM claim WHERE tenant_id=?", String.class, tenant))
                .containsExactly("unmatched", "qualifying");

        ingest(tenant, bundle("2026-12-12", member("missing", "A") + "," + member("one", "B"), ""));
        assertThat(db.queryForObject("SELECT count(*) FROM care_gap WHERE tenant_id=? AND provenance->>'source'='claim'",
                Integer.class, tenant)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT status FROM care_gap WHERE tenant_id=?", String.class, other)).isEqualTo("open");
    }
}
