package com.tidewater.member.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

public record MemberResponse(UUID memberId, String firstName, String lastName, String phone, String careManager,
        Integer riskTier, Timestamp lastContactAt, String lastContactOutcome, List<String> openGaps,
        String consent, boolean deceased, Policy policy) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Policy(boolean eligible, List<String> reasons, String policyVersion, Integer score,
            Contributions contributions) {}

    public record Contributions(int risk, int gaps, int recency) {}
}

