package com.tidewater.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class StatusPageTest {
    @Test
    void statusPageContainsOnlyPublicOperationalLinksAndNoMemberData() throws Exception {
        String html = Files.readString(Path.of("src/main/resources/static/index.html"));

        assertThat(html).contains("/actuator/health", "/actuator/health/readiness");
        assertThat(html).contains("Tidewater service status");
        assertThat(html).doesNotContain("member_id", "phone", "claim_id", "tenant_id");
    }
}
