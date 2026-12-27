package com.tidewater.deployment;

import java.util.Map;

import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

/** Fails fast before the application can serve traffic with unsafe configuration. */
@Component
public final class DeploymentConfiguration {
    @PostConstruct
    void validateAtStartup() {
        validate(System.getenv());
    }

    public static void validate(Map<String, String> values) {
        required(values, "DATABASE_URL");
        required(values, "DATABASE_USERNAME");
        required(values, "DATABASE_PASSWORD");

        String url = values.get("DATABASE_URL");
        if (!url.startsWith("jdbc:postgresql://") || url.contains("\n") || url.contains("\r")) {
            throw new IllegalStateException("DATABASE_URL must be a valid PostgreSQL JDBC URL");
        }


    }

    private static void required(Map<String, String> values, String key) {
        if (values.get(key) == null || values.get(key).isBlank()) {
            throw new IllegalStateException("Missing required deployment setting: " + key);
        }
    }
}
