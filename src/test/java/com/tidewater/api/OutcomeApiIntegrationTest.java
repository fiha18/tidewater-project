package com.tidewater.api;

import com.tidewater.business.BusinessException;
import com.tidewater.security.TenantPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OutcomeApiIntegrationTest extends ApiTestContext {
    @Test void outcomeUsesAuthenticatedTenantAndPreservesReplayAndConflict() throws Exception {
        UUID member = UUID.randomUUID();
        UUID outcome = UUID.randomUUID();
        var at = Instant.parse("2026-01-01T01:00:00Z");
        var body = Map.of("memberId", member, "outcomeType", "reached", "idempotencyKey", "call-1",
                "occurredAt", at.toString(), "tenantId", UUID.randomUUID());
        when(business.outcome(TENANT, member, "call-1", "reached", at))
                .thenReturn(Map.of("outcomeId", outcome, "replayed", false))
                .thenReturn(Map.of("outcomeId", outcome, "replayed", true));
        for (boolean replay : List.of(false, true)) {
            mvc.perform(json("outcomes", body).header("Authorization", REVIEWER))
                    .andExpect(status().is2xxSuccessful()).andExpect(header().string("Cache-Control", containsString("no-store")))
                    .andExpect(jsonPath("$.outcomeId").value(outcome.toString())).andExpect(jsonPath("$.replayed").value(replay));
        }
        when(business.outcome(TENANT, member, "call-1", "reached", at))
                .thenThrow(new BusinessException(409, "IDEMPOTENCY_CONFLICT"));
        mvc.perform(json("outcomes", body).header("Authorization", REVIEWER))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }
}

@ActiveProfiles("demo")
class DemoMemberApiTest extends ApiTestContext {
    @Test void demoReadsUseOnlyFixedTenantAndCannotWrite() throws Exception {
        for (String path : List.of("members/search", "worklists/search")) {
            mvc.perform(json(path, Map.of("careManager", "Casey", "tenantId", TENANT))).andExpect(status().isOk());
            verify(business).search(TenantPrincipal.DEMO_TENANT_ID, "Casey", 25, 0, path.startsWith("worklists"));
        }
        UUID member = UUID.randomUUID();
        when(business.lookup(TenantPrincipal.DEMO_TENANT_ID, member, null)).thenThrow(new BusinessException(404, "MEMBER_NOT_FOUND"));
        mvc.perform(json("members/lookup", Map.of("memberId", member))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
        mvc.perform(json("outcomes", Map.of())).andExpect(status().isUnauthorized());
        mvc.perform(json("members/search", Map.of()).header("Authorization", "Bearer bad")).andExpect(status().isUnauthorized());
    }
}

