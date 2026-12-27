package com.tidewater.member.merge;

import com.tidewater.ingest.domain.SourceMember;
import com.tidewater.member.domain.ConsentState;
import com.tidewater.member.domain.MemberRecord;

import java.time.Instant;
import java.util.Map;

public final class MemberMergeService {
    public record MergeResult(MemberRecord member, Map<String, MergeDecision> decisions, boolean consentConflict) {}

    public MergeResult merge(MemberRecord current, SourceMember source, Instant eventTime) {
        return merge(current, source, eventTime, current.consentState());
    }

    public MergeResult merge(MemberRecord current, SourceMember source, Instant eventTime, ConsentState incomingConsent) {
        if (current.lastContactAt() != null && eventTime.isBefore(current.lastContactAt())) {
            return new MergeResult(current, Map.of("record", MergeDecision.REJECTED_OLDER), false);
        }
        ConsentState consent = restrictive(current.consentState(), incomingConsent);
        boolean conflict = current.consentState() != incomingConsent;
        MemberRecord merged = new MemberRecord(current.id(), current.tenantId(), current.sourceMemberKey(),
                value(source.firstName(), current.firstName()), value(source.lastName(), current.lastName()),
                value(source.phone(), current.phone()), current.phoneValid(), consent, current.deceased(),
                current.attributionState(), eventTime);
        return new MergeResult(merged, Map.of("record", MergeDecision.APPLIED), conflict);
    }

    private String value(String incoming, String existing) { return incoming == null || incoming.isBlank() ? existing : incoming; }
    private ConsentState restrictive(ConsentState a, ConsentState b) {
        if (a == ConsentState.REVOKED || b == ConsentState.REVOKED) return ConsentState.REVOKED;
        if (a == ConsentState.UNKNOWN || b == ConsentState.UNKNOWN) return ConsentState.UNKNOWN;
        return ConsentState.GRANTED;
    }
}
