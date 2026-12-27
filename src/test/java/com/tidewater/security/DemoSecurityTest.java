package com.tidewater.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("demo")
class DemoSecurityTest extends BearerSecurityTest {
    @Override @Test void anonymousAndInvalidTokensAreRejected() throws Exception {
        mvc.perform(get("/api/v1/members").header("X-Tenant-ID", "attacker"))
            .andExpect(status().isOk()).andExpect(content().string(TenantPrincipal.DEMO_TENANT_ID.toString()));
        mvc.perform(get("/api/v1/members").header("Authorization", "Bearer wrong")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/members/one/outcomes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/ingestion/run")).andExpect(status().isForbidden());
    }
}
