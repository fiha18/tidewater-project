package com.tidewater.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.UUID;
import java.util.List;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.DockerClientFactory;

class SchemaMigrationTest {
    @Test
    void flywayCreatesSchemaAndRlsIsolatesTenants() throws Exception {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "Docker is required for PostgreSQL integration");
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")) {
            postgres.start();
            Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()).load().migrate();
            try (Connection admin = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
                UUID tenantA = UUID.randomUUID();
                UUID tenantB = UUID.randomUUID();
                assertThat(count(admin, "SELECT count(*) FROM pg_class WHERE relname IN ('tenant','member','source_event','source_member_mapping','care_gap','claim','outcome','ingestion_run','ingestion_reject')")).isEqualTo(9);
                List<String> constraints = List.of("member_tenant_fk", "source_event_tenant_id_fkey", "source_member_mapping_tenant_id_member_id_fkey", "care_gap_tenant_id_member_id_fkey", "claim_tenant_id_member_id_fkey", "outcome_tenant_id_member_id_fkey", "ingestion_run_tenant_id_fkey", "ingestion_reject_tenant_id_run_id_fkey");
                for (String constraint : constraints) {
                    assertThat(count(admin, "SELECT count(*) FROM pg_constraint WHERE conname = '" + constraint + "'")).as(constraint).isEqualTo(1);
                }
                for (String constraint : List.of("tenant_tenant_key_key", "source_event_tenant_id_event_fingerprint_key", "care_gap_tenant_id_member_id_measure_key_key", "claim_tenant_id_external_claim_key_key", "outcome_tenant_id_idempotency_key_key")) {
                    assertThat(count(admin, "SELECT count(*) FROM pg_constraint WHERE conname = '" + constraint + "'")).as(constraint).isEqualTo(1);
                }
                admin.createStatement().execute("CREATE ROLE test_runtime LOGIN PASSWORD 'test-runtime'");
                admin.createStatement().execute("GRANT USAGE ON SCHEMA public TO test_runtime");
                admin.createStatement().execute("GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO test_runtime");
                admin.createStatement().execute("INSERT INTO tenant VALUES ('" + tenantA + "', 'a', 'A'), ('" + tenantB + "', 'b', 'B')");
                org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> admin.createStatement().execute(
                        "INSERT INTO tenant VALUES ('" + UUID.randomUUID() + "', 'a', 'duplicate key')"));
                UUID memberA = UUID.randomUUID();
                UUID memberB = UUID.randomUUID();
                admin.createStatement().execute("INSERT INTO member (tenant_id, member_id, first_name) VALUES ('" + tenantA + "', '" + memberA + "', 'A'), ('" + tenantB + "', '" + memberB + "', 'B')");
                admin.createStatement().execute("INSERT INTO source_event VALUES ('" + tenantB + "', '" + UUID.randomUUID() + "', 'src', 'fp-b', now(), '{}')");
                admin.createStatement().execute("INSERT INTO source_member_mapping VALUES ('" + tenantB + "', 'src', 'key-b', '" + memberB + "', 'resolved')");
                admin.createStatement().execute("INSERT INTO care_gap VALUES ('" + tenantB + "', '" + UUID.randomUUID() + "', '" + memberB + "', 'm', 'open', current_date, '{}')");
                admin.createStatement().execute("INSERT INTO claim (tenant_id, claim_id, member_id, external_claim_key, claim_state) VALUES ('" + tenantB + "', '" + UUID.randomUUID() + "', '" + memberB + "', 'c-b', 'unmatched')");
                admin.createStatement().execute("INSERT INTO outcome (tenant_id, outcome_id, member_id, idempotency_key, outcome_type, occurred_at) VALUES ('" + tenantB + "', '" + UUID.randomUUID() + "', '" + memberB + "', 'o-b', 'failed', now())");
                UUID runB = UUID.randomUUID();
                admin.createStatement().execute("INSERT INTO ingestion_run (tenant_id, run_id, status) VALUES ('" + tenantB + "', '" + runB + "', 'started')");
                admin.createStatement().execute("INSERT INTO ingestion_reject (tenant_id, reject_id, run_id, reason_code) VALUES ('" + tenantB + "', '" + UUID.randomUUID() + "', '" + runB + "', 'bad')");
                try (Connection runtime = DriverManager.getConnection(postgres.getJdbcUrl(), "test_runtime", "test-runtime")) {
                    runtime.createStatement().execute("SET app.tenant_id = '" + tenantA + "'");
                    for (String table : List.of("tenant", "member", "source_event", "source_member_mapping", "care_gap", "claim", "outcome", "ingestion_run", "ingestion_reject")) {
                        assertThat(count(runtime, "SELECT count(*) FROM " + table)).as(table).isEqualTo(table.equals("tenant") || table.equals("member") ? 1 : 0);
                    }
                    org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> runtime.createStatement().execute(
                            "INSERT INTO member (tenant_id, member_id) VALUES ('" + tenantB + "', '" + UUID.randomUUID() + "')"));
                    org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> runtime.createStatement().execute(
                            "INSERT INTO source_event VALUES ('" + tenantA + "', '" + UUID.randomUUID() + "', 'src', 'fp-a', now(), '{}'), ('" + tenantA + "', '" + UUID.randomUUID() + "', 'src', 'fp-a', now(), '{}')"));
                    runtime.createStatement().execute("INSERT INTO source_member_mapping VALUES ('" + tenantA + "', 'src', 'key-b', '" + memberA + "', 'resolved')");
                    org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> runtime.createStatement().execute(
                            "INSERT INTO source_member_mapping VALUES ('" + tenantA + "', 'src', 'key-b', '" + memberA + "', 'resolved')"));
                    runtime.createStatement().execute("INSERT INTO care_gap VALUES ('" + tenantA + "', '" + UUID.randomUUID() + "', '" + memberA + "', 'm', 'open', current_date, '{}')");
                    org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> runtime.createStatement().execute(
                            "INSERT INTO care_gap VALUES ('" + tenantA + "', '" + UUID.randomUUID() + "', '" + memberA + "', 'm', 'open', current_date, '{}')"));
                    runtime.createStatement().execute("INSERT INTO claim (tenant_id, claim_id, member_id, external_claim_key, claim_state) VALUES ('" + tenantA + "', '" + UUID.randomUUID() + "', '" + memberA + "', 'c-a', 'unmatched')");
                    org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> runtime.createStatement().execute(
                            "INSERT INTO claim (tenant_id, claim_id, member_id, external_claim_key, claim_state) VALUES ('" + tenantA + "', '" + UUID.randomUUID() + "', '" + memberA + "', 'c-a', 'unmatched')"));
                    runtime.createStatement().execute("INSERT INTO outcome (tenant_id, outcome_id, member_id, idempotency_key, outcome_type, occurred_at) VALUES ('" + tenantA + "', '" + UUID.randomUUID() + "', '" + memberA + "', 'o-a', 'failed', now())");
                    org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> runtime.createStatement().execute(
                            "INSERT INTO outcome (tenant_id, outcome_id, member_id, idempotency_key, outcome_type, occurred_at) VALUES ('" + tenantA + "', '" + UUID.randomUUID() + "', '" + memberA + "', 'o-a', 'failed', now())"));
                }
            }
        }
    }

    private static int count(Connection connection, String sql) throws Exception {
        try (ResultSet result = connection.createStatement().executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }
}
