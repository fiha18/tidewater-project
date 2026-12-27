package com.tidewater.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@SpringJUnitWebConfig(BearerSecurityTest.Config.class)
@TestPropertySource(properties = {
    "REVIEWER_API_TOKEN=reviewer-test-token-01234567890123456789",
    "ADMIN_API_TOKEN=admin-test-token-01234567890123456789012",
    "API_TENANT_ID=11111111-1111-1111-1111-111111111111"})
class BearerSecurityTest {
    static final String REVIEWER = "Bearer reviewer-test-token-01234567890123456789";
    static final String ADMIN = "Bearer admin-test-token-01234567890123456789012";
    @Configuration @EnableWebMvc @Import({SecurityConfiguration.class, Routes.class}) static class Config {}
    @RestController static class Routes {
        @GetMapping({"/", "/status", "/v3/api-docs", "/actuator/health/readiness"}) String publicRoute() { return "public"; }
        @GetMapping("/api/v1/members") String members(@AuthenticationPrincipal TenantPrincipal principal) { return principal.tenantId().toString(); }
        @PostMapping("/api/v1/members/one/outcomes") String outcome() { return "saved"; }
        @PostMapping("/api/v1/ingestion/run") String ingest() { return "ingested"; }
        @GetMapping("/api/v1/ingestion/run") String runs() { return "runs"; }
    }
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    MockMvc mvc;
    @BeforeEach void setup() { mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build(); }
    @Test void publicRoutesWorkWithoutCredentials() throws Exception {
        for (String path : new String[]{"/", "/status", "/v3/api-docs", "/actuator/health/readiness"}) mvc.perform(get(path)).andExpect(status().isOk());
    }
    @Test void anonymousAndInvalidTokensAreRejected() throws Exception {
        mvc.perform(get("/api/v1/members")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/members").header("Authorization", "Bearer wrong")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/members").header("Authorization", "Basic x")).andExpect(status().isUnauthorized());
    }
    @Test void tenantHeadersAndQueryCannotChangeServerTenant() throws Exception {
        mvc.perform(get("/api/v1/members").header("Authorization", REVIEWER).header("X-Tenant-ID", "attacker").param("tenantId", "attacker"))
            .andExpect(status().isOk()).andExpect(content().string("11111111-1111-1111-1111-111111111111"));
    }
    @Test void reviewerCanSaveOutcomesButCannotIngestOrReadIngestion() throws Exception {
        mvc.perform(post("/api/v1/members/one/outcomes").header("Authorization", REVIEWER)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/ingestion/run").header("Authorization", REVIEWER)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/ingestion/run").header("Authorization", REVIEWER)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/ingestion/run").header("Authorization", ADMIN)).andExpect(status().isOk());
    }
    @Test void otherWritesAndActuatorEndpointsStayClosed() throws Exception {
        mvc.perform(delete("/api/v1/members").header("Authorization", ADMIN)).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/env").header("Authorization", ADMIN)).andExpect(status().isForbidden());
    }
}
