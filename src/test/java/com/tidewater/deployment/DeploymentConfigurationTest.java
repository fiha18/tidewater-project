package com.tidewater.deployment;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.Map;

import org.junit.jupiter.api.Test;

class DeploymentConfigurationTest {
    @Test
    void rejectsMissingDatabaseConfiguration() {
        assertThatThrownBy(() -> DeploymentConfiguration.validate(Map.of(
                "REVIEWER_API_TOKEN", "reviewer",
                "ADMIN_API_TOKEN", "admin")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DATABASE_URL");
    }

    @Test
    void rejectsInvalidDatabaseUrl() {
        assertThatThrownBy(() -> DeploymentConfiguration.validate(Map.of(
                "DATABASE_URL", "https://database.example",
                "DATABASE_USERNAME", "runtime",
                "DATABASE_PASSWORD", "secret",
                "REVIEWER_API_TOKEN", "reviewer",
                "ADMIN_API_TOKEN", "admin")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DATABASE_URL");
    }

    @Test
    void acceptsDatabaseConfiguration() {
        assertThatCode(() -> DeploymentConfiguration.validate(Map.of(
                "DATABASE_URL", "jdbc:postgresql://db:5432/tidewater",
                "DATABASE_USERNAME", "runtime",
                "DATABASE_PASSWORD", "secret")))
                .doesNotThrowAnyException();
    }
}
