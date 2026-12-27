package com.tidewater.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;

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
                var tables = admin.createStatement().executeQuery("SELECT count(*) FROM pg_class WHERE relname IN ('tenant','member','source_event','source_member_mapping','care_gap','claim','outcome','ingestion_run','ingestion_reject')");
                tables.next();
                assertThat(tables.getInt(1)).isEqualTo(9);
                admin.createStatement().execute("CREATE ROLE test_runtime LOGIN PASSWORD 'test-runtime'");
                admin.createStatement().execute("GRANT USAGE ON SCHEMA public TO test_runtime");
                admin.createStatement().execute("GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO test_runtime");
                admin.createStatement().execute("INSERT INTO tenant VALUES ('" + tenantA + "', 'a', 'A'), ('" + tenantB + "', 'b', 'B')");
                try (Connection runtime = DriverManager.getConnection(postgres.getJdbcUrl(), "test_runtime", "test-runtime")) {
                    runtime.createStatement().execute("SET app.tenant_id = '" + tenantA + "'");
                    runtime.createStatement().execute("INSERT INTO member (tenant_id, member_id, first_name) VALUES ('" + tenantA + "', '" + UUID.randomUUID() + "', 'A')");
                    var visible = runtime.createStatement().executeQuery("SELECT count(*) FROM member");
                    visible.next();
                    assertThat(visible.getInt(1)).isEqualTo(1);
                    org.junit.jupiter.api.Assertions.assertThrows(Exception.class, () -> runtime.createStatement().execute(
                            "INSERT INTO member (tenant_id, member_id) VALUES ('" + tenantB + "', '" + UUID.randomUUID() + "')"));
                }
            }
        }
    }
}
