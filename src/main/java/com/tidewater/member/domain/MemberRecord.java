package com.tidewater.member.domain;
import java.time.Instant;
import java.util.UUID;
public record MemberRecord(UUID id, UUID tenantId, String sourceMemberKey, String firstName, String lastName,
                           String phone, boolean phoneValid, ConsentState consentState, boolean deceased,
                           AttributionState attributionState, Instant lastContactAt) {}
