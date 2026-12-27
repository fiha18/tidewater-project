package com.tidewater.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewater.business.MemberBusinessService;
import com.tidewater.business.TenantTransactions;
import com.tidewater.business.WorklistPolicy;
import com.tidewater.ingest.FileSourceAdapter;
import com.tidewater.ingest.IngestionService;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
public abstract class MemberIngestFixture {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");
    protected final UUID tenant = UUID.randomUUID();
    protected JdbcTemplate db;
    protected MemberBusinessService business;

    @BeforeEach
    void connect() {
        var data = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(data).load().migrate();
        db = new JdbcTemplate(data);
        var tx = new TenantTransactions(db, new DataSourceTransactionManager(data));
        var mapper = new ObjectMapper();
        var ingestion = new IngestionService(db, tx, mapper, new FileSourceAdapter());
        business = new MemberBusinessService(db, tx, mapper, new WorklistPolicy("2026-12-16", 100, 10, "test"), ingestion);
    }

    protected static List<MultipartFile> bundle(String date, String members, String claims) {
        var files = new ArrayList<MultipartFile>();
        files.add(json("metadata.json", """
                {"type":"metadata","snapshot_date":"%s"}
                """.formatted(date)));
        for (int page = 1; page <= 5; page++) {
            files.add(json("members-" + page + ".json", """
                    {"type":"member_page","page_number":%d,"page_count":5,"records":[%s]}
                    """.formatted(page, page == 1 ? members : "")));
        }
        files.add(json("claims.json", """
                {"type":"claims","records":[%s]}
                """.formatted(claims)));
        return files;
    }

    private static MultipartFile json(String name, String body) {
        return new MockMultipartFile("files", name, "application/json", body.getBytes(StandardCharsets.UTF_8));
    }

    protected static String member(String id, String... measures) {
        return """
                {"member_id":"%s","first_name":"Test","last_name":"Member","open_gaps":["%s"]}
                """.formatted(id, String.join("\",\"", measures));
    }

    protected static String claim(String id, String member, String measure, String date, String state, boolean closes) {
        return """
                {"claim_id":"%s","member_id":"%s","measure_key":"%s","service_date":"%s","claim_state":"%s","closes_gap":%s}
                """.formatted(id, member, measure, date, state, closes);
    }

    protected void ingest(UUID tenantId, List<MultipartFile> files) {
        assertThat(business.ingest(tenantId, files)).containsEntry("status", "completed");
    }
}
