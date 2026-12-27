package com.tidewater.member.domain;
import java.time.LocalDate;
import java.util.UUID;
public record CareGap(UUID id, UUID memberId, String measureKey, Status status, LocalDate snapshotDate) {
    public enum Status { OPEN, CLOSED, UNKNOWN }
}
