package com.tidewater.admin.api;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewater.business.MemberBusinessService;
import com.tidewater.security.TenantPrincipal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(path = "/api/v1/admin/ingest-runs", produces = "application/json")
public record IngestionStatusController(MemberBusinessService members, ObjectMapper mapper) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RejectCount(@JsonAlias("reason_code") String reasonCode, long count) {}

    public record RunResponse(UUID runId, String status, Instant startedAt, Instant completedAt,
            List<String> fileNames, int filesProcessed, int recordsReceived, int insertedCount,
            int updatedCount, int unchangedCount, int rejectedCount, int ambiguousCount, int unmatchedClaims,
            @JsonInclude(JsonInclude.Include.NON_NULL) List<RejectCount> rejects) {}

    @GetMapping
    public List<RunResponse> runs(@AuthenticationPrincipal TenantPrincipal principal) {
        return members.runs(principal.tenantId()).stream().map(row -> project(row, null)).toList();
    }

    @GetMapping("/{runId}")
    public RunResponse run(@AuthenticationPrincipal TenantPrincipal principal, @PathVariable UUID runId) {
        var row = members.run(principal.tenantId(), runId);
        var rejects = ((List<?>) row.get("rejects")).stream()
                .map(reason -> mapper.convertValue(reason, RejectCount.class)).toList();
        return project(row, rejects);
    }

    private RunResponse project(Map<String, Object> row, List<RejectCount> rejects) {
        List<String> names;
        try {
            names = mapper.readerForListOf(String.class).readValue(row.get("file_names").toString());
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("INVALID_STORED_FILE_NAMES");
        }
        return new RunResponse((UUID) row.get("run_id"), (String) row.get("status"),
                instant(row.get("started_at")), instant(row.get("completed_at")), names,
                count(row, "files_processed"), count(row, "records_received"), count(row, "inserted_count"),
                count(row, "updated_count"), count(row, "unchanged_count"), count(row, "rejected_count"),
                count(row, "ambiguous_count"), count(row, "unmatched_claims"), rejects);
    }

    private static Instant instant(Object value) {
        return value == null ? null : ((Timestamp) value).toInstant();
    }

    private static int count(Map<String, Object> row, String column) {
        return (int) row.get(column);
    }
}

