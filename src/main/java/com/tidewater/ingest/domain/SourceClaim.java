package com.tidewater.ingest.domain;
import java.time.LocalDate;
public record SourceClaim(String claimId, String memberId, String measureKey, LocalDate serviceDate,
                          String claimState, boolean closesGap) {}
