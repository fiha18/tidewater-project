package com.tidewater.member.merge;

import com.tidewater.ingest.domain.SourceMember;
import com.tidewater.member.domain.*;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class MemberMergeServiceTest {
    private final MemberMergeService service = new MemberMergeService();
    private final Instant old = Instant.parse("2026-01-01T00:00:00Z");
    private final Instant newer = Instant.parse("2026-02-01T00:00:00Z");

    @Test void newerEventWinsAndOlderEventIsRejected() {
        var base = member("Ada", "Lovelace", "111", ConsentState.GRANTED, newer);
        var result = service.merge(base, new SourceMember("k", "Grace", "Hopper", "222"), old);
        assertThat(result.member().firstName()).isEqualTo("Ada");
        assertThat(result.member().phone()).isEqualTo("111");
        assertThat(result.decisions()).containsValue(MergeDecision.REJECTED_OLDER);
    }

    @Test void nullSourceValuesPreserveKnownValues() {
        var base = member("Ada", "Lovelace", "111", ConsentState.GRANTED, old);
        var result = service.merge(base, new SourceMember("k", null, "", null), newer);
        assertThat(result.member().firstName()).isEqualTo("Ada");
        assertThat(result.member().lastName()).isEqualTo("Lovelace");
        assertThat(result.member().phone()).isEqualTo("111");
    }

    @Test void equalTimeConsentChoosesRestrictiveValueAndFlagsConflict() {
        var base = member("Ada", "Lovelace", "111", ConsentState.GRANTED, old);
        var result = service.merge(base, new SourceMember("k", "Ada", "Lovelace", "111"), old, ConsentState.REVOKED);
        assertThat(result.member().consentState()).isEqualTo(ConsentState.REVOKED);
        assertThat(result.consentConflict()).isTrue();
    }

    private MemberRecord member(String first, String last, String phone, ConsentState consent, Instant time) {
        return new MemberRecord(UUID.randomUUID(), UUID.randomUUID(), "k", first, last, phone, true, consent, false, AttributionState.ACTIVE, time);
    }
}
