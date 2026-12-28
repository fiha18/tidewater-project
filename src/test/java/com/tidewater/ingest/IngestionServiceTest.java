package com.tidewater.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tidewater.deployment.DeploymentConfiguration;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"ADMIN_API_TOKEN=" + IngestionServiceTest.ADMIN,
        "REVIEWER_API_TOKEN=" + IngestionServiceTest.REVIEWER, "API_TENANT_ID=" + IngestionServiceTest.TENANT,
        "test.context=postgres-ingestion"})
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IngestionServiceTest {
    static final String ADMIN = "synthetic-admin-token-for-ingestion-tests";
    static final String REVIEWER = "synthetic-review-token-for-ingestion-tests";
    static final String TENANT = "aaaaaaaa-0000-0000-0000-aaaaaaaaaaaa";
    static final UUID tenant = UUID.fromString(TENANT);
    @Container static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @MockitoBean DeploymentConfiguration environmentChecks;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    @Autowired DataSource dataSource;

    @Test @Order(1)
    void startupAndUnauthorizedRequestsCreateNoRuns() throws Exception {
        var part = bundle("startup").getFirst();
        mvc.perform(multipart("/api/v1/admin/ingest").file(part)).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/v1/admin/ingest").file(part).header("Authorization", "Bearer " + REVIEWER))
                .andExpect(status().isForbidden());
        assertThat(db.queryForObject("SELECT count(*) FROM ingestion_run", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM member", Integer.class)).isZero();
    }

    @Test @Order(2)
    void sevenFilesAndReorderedReplayHaveSeparateAccurateAudits() throws Exception {
        var files = bundle("replay");
        var first = upload(files, 200);
        assertRun(first, "completed", 7, 3, 3, 0, 0, 0);
        assertThat(first.path("unmatchedClaims").asInt()).isOne();
        assertThat(db.queryForObject("SELECT file_names::text FROM ingestion_run WHERE tenant_id=? AND run_id=?",
                String.class, tenant, UUID.fromString(first.path("runId").asText())))
                .contains("metadata.json", "members_page_5.json", "recent_claims.json");
        assertThat(db.queryForObject("SELECT count(*) FROM claim WHERE tenant_id=? AND claim_state='unmatched'",
                Integer.class, tenant)).isOne();
        assertThat(db.queryForObject("SELECT status FROM care_gap WHERE tenant_id=? AND measure_key='A'",
                String.class, tenant)).isEqualTo("closed");
        var before = db.queryForList("SELECT * FROM member WHERE tenant_id=?", tenant);
        Collections.reverse(files);
        var replay = upload(files, 200);
        assertRun(replay, "completed", 7, 3, 0, 0, 3, 0);
        assertThat(replay.path("runId")).isNotEqualTo(first.path("runId"));
        assertThat(db.queryForList("SELECT * FROM member WHERE tenant_id=?", tenant)).isEqualTo(before);
    }

    @Test
    void memberUpdatesAndNewAmbiguitiesAreCountedInTheRunThatCreatesThem() throws Exception {
        var files = bundle("audit");
        var page = (ObjectNode) mapper.readTree(files.get(1).getBytes());
        var rows = page.withArray("data");
        var first = (ObjectNode) rows.get(0);
        var second = first.deepCopy().put("member_id", "audit-b");
        rows.add(second);
        files.set(1, file("members_page_1.json", page.toString()));
        assertRun(upload(files, 200), "completed", 7, 4, 4, 0, 0, 0);

        for (var member : List.of(first, second)) {
            member.put("birth_year", 1980).put("sex", "F").put("phone", "2025550100");
        }
        rows.add(first.deepCopy().put("member_id", "audit-c"));
        files.set(1, file("members_page_1.json", page.toString()));
        var updated = upload(files, 200);
        var audit = db.queryForMap("SELECT * FROM ingestion_run WHERE tenant_id=? AND run_id=?",
                tenant, UUID.fromString(updated.path("runId").asText()));
        assertThat(audit).containsEntry("records_received", 5).containsEntry("updated_count", 2)
                .containsEntry("inserted_count", 1).containsEntry("unchanged_count", 2).containsEntry("ambiguous_count", 1);
        assertRun(upload(files, 200), "completed", 7, 5, 0, 0, 5, 0);
    }

    @Test
    void malformedAndIncompleteBatchesLeavePriorAttributionIntact() throws Exception {
        var seed = bundle("existing");
        upload(seed, 200);
        var partial = bundle("partial");
        partial.remove(5);
        var missing = upload(partial, 400);
        assertRun(missing, "rejected", 6, 3, 0, 0, 0, 1);
        assertReasons(missing, "MISSING_MEMBER_PAGE");
        var malformed = bundle("partial");
        malformed.set(1, file("private-filename", "{"));
        var invalid = upload(malformed, 400);
        assertRun(invalid, "rejected", 7, 2, 0, 0, 0, 2);
        assertReasons(invalid, "MALFORMED_JSON", "MISSING_MEMBER_PAGE");
        assertThat(db.queryForObject("SELECT file_names::text FROM ingestion_run WHERE tenant_id=? AND run_id=?",
                String.class, tenant, UUID.fromString(invalid.path("runId").asText())))
                .contains("unknown").doesNotContain("private-filename");
        var invalidRow = bundle("partial");
        invalidRow.set(6, file("recent_claims.json", "{\"data\":[{}]}"));
        var rejectedRow = upload(invalidRow, 400);
        assertRun(rejectedRow, "rejected", 7, 2, 0, 0, 0, 1);
        assertReasons(rejectedRow, "MISSING_CLAIM_FIELD");
        assertThat(db.queryForList("SELECT attribution_state FROM member WHERE tenant_id=? AND source_member_key='existing'",
                String.class, tenant)).containsExactly("active");
        assertThat(db.queryForObject("SELECT count(*) FROM member WHERE tenant_id=? AND source_member_key='partial'",
                Integer.class, tenant)).isZero();
    }

    @Test
    void claimWriteFailureRollsBackMemberAndEventButKeepsFailedRun() throws Exception {
        db.execute("""
                ALTER TABLE claim ADD CONSTRAINT force_test_failure CHECK (source_member_key <> 'rollback')
                """);
        try {
            var response = upload(bundle("rollback"), 500);
            assertThat(response.path("code").asText()).isEqualTo("INGESTION_FAILED");
            var failed = db.queryForMap("SELECT * FROM ingestion_run WHERE tenant_id=? AND status='failed'", tenant);
            assertThat(failed).containsEntry("rejected_count", 1).containsEntry("inserted_count", 0)
                    .containsEntry("records_received", 3);
            assertThat(failed.get("completed_at")).isNotNull();
            assertThat(db.queryForList("SELECT reason_code FROM ingestion_reject WHERE tenant_id=? AND run_id=?",
                    String.class, tenant, failed.get("run_id"))).containsExactly("PROCESSING_FAILED");
            assertThat(db.queryForObject("SELECT count(*) FROM member WHERE tenant_id=? AND source_member_key='rollback'",
                    Integer.class, tenant)).isZero();
        } finally {
            db.execute("ALTER TABLE claim DROP CONSTRAINT force_test_failure");
        }
        assertRun(upload(bundle("rollback"), 200), "completed", 7, 3, 3, 0, 0, 0);
    }

    @Test
    void overlappingUploadsWaitForTheTenantLockAndCommitOnlyOnce() throws Exception {
        try (var connection = dataSource.getConnection(); var workers = Executors.newFixedThreadPool(2)) {
            connection.setAutoCommit(false);
            try (var lock = connection.prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?,0))")) {
                lock.setString(1, TENANT);
                lock.execute();
            }
            var first = workers.submit(() -> upload(bundle("overlap"), 200));
            var second = workers.submit(() -> upload(bundle("overlap"), 200));
            try {
                org.awaitility.Awaitility.await().atMost(10, TimeUnit.SECONDS).untilAsserted(() ->
                        assertThat(db.queryForObject("SELECT count(*) FROM ingestion_run WHERE tenant_id=? AND status='started'",
                                Integer.class, tenant)).isEqualTo(2));
                assertThat(db.queryForObject("SELECT count(*) FROM member WHERE tenant_id=? AND source_member_key='overlap'",
                        Integer.class, tenant)).isZero();
            } finally {
                connection.rollback();
            }
            var results = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            assertThat(results).extracting(result -> result.path("insertedCount").asInt())
                    .containsExactlyInAnyOrder(0, 3);
            assertThat(results).extracting(result -> result.path("unchangedCount").asInt())
                    .containsExactlyInAnyOrder(3, 0);
        }
    }

    private void assertRun(JsonNode response, String state, int files, int received, int inserted,
                           int updated, int unchanged, int rejects) {
        var row = db.queryForMap("SELECT * FROM ingestion_run WHERE tenant_id=? AND run_id=?", tenant,
                UUID.fromString(response.path("runId").asText()));
        assertThat(row).containsEntry("status", state).containsEntry("files_processed", files)
                .containsEntry("records_received", received).containsEntry("inserted_count", inserted)
                .containsEntry("updated_count", updated).containsEntry("unchanged_count", unchanged)
                .containsEntry("rejected_count", rejects).containsEntry("ambiguous_count", 0);
        assertThat(row.get("completed_at")).isNotNull();
        assertThat(response.path("status").asText()).isEqualTo(state);
    }

    private void assertReasons(JsonNode run, String... reasons) {
        assertThat(db.queryForList("SELECT reason_code FROM ingestion_reject WHERE tenant_id=? AND run_id=?",
                String.class, tenant, UUID.fromString(run.path("runId").asText())))
                .containsExactlyInAnyOrder(reasons);
    }

    private JsonNode upload(List<MockMultipartFile> files, int expected) throws Exception {
        var request = multipart("/api/v1/admin/ingest");
        files.forEach(request::file);
        var response = mvc.perform(request.header("Authorization", "Bearer " + ADMIN)
                        .header("X-Tenant-ID", UUID.randomUUID().toString()))
                .andExpect(status().is(expected)).andReturn().getResponse();
        return mapper.readTree(response.getContentAsByteArray());
    }

    private static List<MockMultipartFile> bundle(String key) {
        var files = new ArrayList<MockMultipartFile>();
        files.add(file("metadata.json", """
                {"api_version":"v1","pagination":{"page_size":25},"fields":{}}
                """));
        for (int page = 1; page <= 5; page++) {
            String next = page == 5 ? "null" : "\"/v1/members?page=" + (page + 1) + "\"";
            String member = """
                    {"member_id":"%s","first_name":"Test","last_name":"Member","open_gaps":["A"]}
                    """.formatted(key);
            files.add(file("members_page_" + page + ".json", """
                    {"page":%d,"total_pages":5,"page_size":25,"next_page":%s,"snapshot_date":"2026-12-10","data":[%s]}
                    """.formatted(page, next, page == 1 ? member : "")));
        }
        files.add(file("recent_claims.json", """
                {"data":[{"member_id":"%s","code":"A","service_date":"2026-12-12","received_date":"2026-12-15","note":"closes_gap"},
                         {"member_id":"%s-missing","code":"B","service_date":"2026-12-12","received_date":"2026-12-15","note":"informational"}]}
                """.formatted(key, key)));
        return files;
    }

    private static MockMultipartFile file(String name, String body) {
        return new MockMultipartFile("files", name, "application/json", body.getBytes(StandardCharsets.UTF_8));
    }
}
