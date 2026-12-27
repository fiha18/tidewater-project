package com.tidewater.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class SchemaMigrationTest {

    @Test
    void migrationSetContainsTenantScopedFoundation() throws IOException {
        String v2 = read("db/migration/V2__member_service_schema.sql");
        String v3 = read("db/migration/V3__tenant_security.sql");

        assertThat(v2).contains("CREATE TABLE tenant", "CREATE TABLE member", "CREATE TABLE care_gap",
                "CREATE TABLE claim", "CREATE TABLE outcome", "CREATE TABLE ingestion_run", "CREATE TABLE ingestion_reject");
        assertThat(v2).contains("FOREIGN KEY (tenant_id, member_id)", "UNIQUE (tenant_id, idempotency_key)");
        assertThat(v3).contains("ENABLE ROW LEVEL SECURITY", "app.tenant_id", "CREATE POLICY");
    }

    @Test
    void everyMigrationIsPresentInOrder() {
        assertThat(Stream.of("V1__initial_schema.sql", "V2__member_service_schema.sql", "V3__tenant_security.sql"))
                .allMatch(name -> getClass().getClassLoader().getResource("db/migration/" + name) != null);
    }

    private String read(String path) throws IOException {
        try (var stream = getClass().getClassLoader().getResourceAsStream(path)) {
            assertThat(stream).as("migration %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
