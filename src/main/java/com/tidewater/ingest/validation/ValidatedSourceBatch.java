package com.tidewater.ingest.validation;
import com.tidewater.ingest.domain.SourceClaim;
import com.tidewater.ingest.domain.SourceMember;
import java.time.LocalDate;
import java.util.List;
public record ValidatedSourceBatch(Metadata metadata, List<SourceMember> memberRecords, List<SourceClaim> claims,
                                   List<ValidationIssue> errors, int recordsReceived) {
    public ValidatedSourceBatch {
        memberRecords = List.copyOf(memberRecords);
        claims = List.copyOf(claims);
        errors = List.copyOf(errors);
    }
    public record Metadata(LocalDate snapshotDate) {}
}
