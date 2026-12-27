package com.tidewater.ingest;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

public record IngestionResult(UUID runId, String status, int filesProcessed, int recordsReceived,
        int insertedCount, int updatedCount, int unchangedCount, int ambiguousCount, int unmatchedClaims,
        List<String> rejectReasons) {
    public IngestionResult {
        rejectReasons = List.copyOf(rejectReasons);
    }

    @JsonProperty
    public int rejectedCount() {
        return rejectReasons.size();
    }
}
