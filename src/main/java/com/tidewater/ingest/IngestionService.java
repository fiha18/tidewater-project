package com.tidewater.ingest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewater.business.BusinessException;
import com.tidewater.business.TenantTransactions;
import com.tidewater.claim.ClaimReconciliationService;
import com.tidewater.ingest.persistence.IngestionRepository;
import com.tidewater.ingest.validation.ValidatedSourceBatch;
import com.tidewater.ingest.validation.ValidationIssue;
import com.tidewater.member.persistence.MemberRepository;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class IngestionService {
    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);
    private final FileSourceAdapter source;
    private final TenantTransactions transactions;
    private final IngestionRepository runs;
    private final MemberRepository members;
    private final ClaimReconciliationService claims;
    private final ObjectMapper mapper;

    public IngestionService(JdbcTemplate db, TenantTransactions transactions, ObjectMapper mapper,
            FileSourceAdapter source) {
        this.source = source;
        this.transactions = transactions;
        this.runs = new IngestionRepository(db);
        this.members = new MemberRepository(db, mapper);
        this.claims = new ClaimReconciliationService(db);
        this.mapper = mapper;
    }

    // Commit the started run before processing, even when a caller already has a transaction.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public IngestionResult ingest(UUID tenant, List<MultipartFile> files) {
        var names = source.fileNames(files);
        var runId = UUID.randomUUID();
        int count = names.size();
        transactions.run(tenant, () -> {
            runs.start(tenant, runId, count, mapper.valueToTree(names).toString());
            return null;
        });

        int received = 0;
        IngestionResult result;
        try {
            var batch = source.read(files);
            received = batch.recordsReceived();
            result = transactions.run(tenant, () -> {
                runs.lockTenant(tenant);
                var summary = process(tenant, runId, count, batch);
                runs.finish(tenant, summary);
                return summary;
            });
        } catch (RuntimeException failure) {
            var failed = new IngestionResult(runId, "failed", count, received, 0, 0, 0,
                    0, 0, List.of("PROCESSING_FAILED"));
            transactions.run(tenant, () -> {
                runs.finish(tenant, failed);
                return null;
            });
            log.error("ingestion tenant={} run={} status=failed", tenant, runId);
            throw new BusinessException(500, "INGESTION_FAILED");
        }
        log.info("ingestion tenant={} run={} status={} received={} inserted={} updated={} unchanged={} rejected={}",
                tenant, runId, result.status(), received, result.insertedCount(), result.updatedCount(),
                result.unchangedCount(), result.rejectedCount());
        return result;
    }

    private IngestionResult process(UUID tenant, UUID run, int files, ValidatedSourceBatch batch) {
        if (!batch.errors().isEmpty()) {
            var reasons = batch.errors().stream().map(ValidationIssue::reasonCode).toList();
            return new IngestionResult(run, "rejected", files, batch.recordsReceived(), 0, 0, 0, 0, 0, reasons);
        }
        var date = batch.metadata().snapshotDate();
        var memberCounts = members.applySnapshot(tenant, date, batch.memberRecords());
        var claimCounts = claims.reconcile(tenant, batch.claims(), date.withMonth(12).withDayOfMonth(31));
        return new IngestionResult(run, "completed", files, batch.recordsReceived(),
                memberCounts.inserted() + claimCounts.inserted(), memberCounts.updated(),
                memberCounts.unchanged() + batch.claims().size() - claimCounts.inserted(),
                memberCounts.ambiguous(), claimCounts.unmatched(), List.of());
    }
}
