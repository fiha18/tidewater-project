package com.tidewater.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewater.business.BusinessException;
import com.tidewater.business.MemberBusinessService;
import com.tidewater.security.SecurityConfiguration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = ApiTestContext.Config.class, properties = {
        "management.endpoint.health.group.readiness.include=readinessState",
        "API_TENANT_ID=11111111-1111-1111-1111-111111111111",
        "REVIEWER_API_TOKEN=reviewer-test-token-01234567890123456789",
        "ADMIN_API_TOKEN=admin-test-token-01234567890123456789012"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
abstract class ApiTestContext {
    @Configuration
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @Import(SecurityConfiguration.class)
    @ComponentScan({"com.tidewater.api", "com.tidewater.member.api", "com.tidewater.worklist.api",
            "com.tidewater.outcome.api", "com.tidewater.admin.api"})
    static class Config {}

    static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final String REVIEWER = "Bearer reviewer-test-token-01234567890123456789";
    static final String ADMIN = "Bearer admin-test-token-01234567890123456789012";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean MemberBusinessService business;

    MockHttpServletRequestBuilder json(String path, Object body) throws Exception {
        return post("/api/v1/" + path).contentType("application/json").content(mapper.writeValueAsBytes(body));
    }
}

class MemberApiIntegrationTest extends ApiTestContext {
    @Test void lookupAndSearchKeepExcludedMembersAndIgnoreCallerTenant() throws Exception {
        UUID id = UUID.randomUUID();
        var member = Map.<String, Object>of("memberId", id, "deceased", false, "openGaps", List.of("A"),
                "policy", Map.of("eligible", false, "reasons", List.of("CONSENT_UNKNOWN"), "policyVersion", "v1"));
        when(business.lookup(TENANT, null, "source-1")).thenReturn(member);
        when(business.search(TENANT, "Casey", 2, 4, false)).thenReturn(List.of(member));

        mvc.perform(json("members/lookup", Map.of("sourceMemberId", "source-1", "tenantId", UUID.randomUUID()))
                        .param("tenantId", "other").header("X-Tenant-ID", "other").header("Authorization", REVIEWER))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.memberId").value(id.toString()))
                .andExpect(jsonPath("$.policy.reasons[0]").value("CONSENT_UNKNOWN"));
        mvc.perform(json("members/search", Map.of("careManager", "Casey", "limit", 2, "offset", 4))
                        .header("Authorization", REVIEWER))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].policy.eligible").value(false));
    }

    @Test void worklistUsesRankedSearchAndExposesScoreBreakdown() throws Exception {
        var policy = Map.of("eligible", true, "reasons", List.of(), "score", 140, "policyVersion", "v1",
                "contributions", Map.of("risk", 100, "gaps", 10, "recency", 30));
        when(business.search(TENANT, "Casey", 25, 0, true)).thenReturn(List.of(Map.of("policy", policy)));
        mvc.perform(json("worklists/search", Map.of("careManager", "Casey")).header("Authorization", ADMIN))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$[0].policy.score").value(140))
                .andExpect(jsonPath("$[0].policy.policyVersion").value("v1"))
                .andExpect(jsonPath("$[0].policy.contributions.recency").value(30));
    }

    @Test void rejectsInvalidSelectorsAndUnboundedSearches() throws Exception {
        for (var selector : List.of(Map.of(), Map.of("memberId", "invalid"), Map.of("sourceMemberId", " "),
                Map.of("sourceMemberId", "s".repeat(257)), Map.of("memberId", UUID.randomUUID(), "sourceMemberId", "s"))) {
            mvc.perform(json("members/lookup", selector).header("Authorization", REVIEWER)).andExpect(status().isBadRequest());
        }
        for (String path : List.of("members/search", "worklists/search")) {
            for (var filter : List.of(Map.of("careManager", " "), Map.of("careManager", "x".repeat(257)),
                    Map.of("careManager", "x", "limit", 0), Map.of("careManager", "x", "limit", 101),
                    Map.of("careManager", "x", "offset", -1), Map.of("careManager", "x", "offset", 100001))) {
                mvc.perform(json(path, filter).header("Authorization", REVIEWER)).andExpect(status().isBadRequest());
            }
        }
        verifyNoInteractions(business);
    }

    @Test void adminReadsOnlyRunAuditAndAggregateReasons() throws Exception {
        UUID id = UUID.randomUUID();
        var row = new java.util.HashMap<>(Map.<String, Object>of("run_id", id, "status", "rejected", "records_received", 3,
                "rejected_count", 2, "file_names", "[\"claims.json\"]", "tenant_id", TENANT,
                "rejects", List.of(Map.of("reason_code", "INVALID_RECORD", "count", 2L, "source_reference", "private"))));
        for (String field : List.of("files_processed", "inserted_count", "updated_count", "unchanged_count",
                "ambiguous_count", "unmatched_claims")) row.put(field, 0);
        when(business.runs(TENANT)).thenReturn(List.of(row));
        when(business.run(TENANT, id)).thenReturn(row);
        String path = "/api/v1/admin/ingest-runs";
        mvc.perform(get(path).header("Authorization", ADMIN)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].runId").value(id.toString())).andExpect(jsonPath("$[0].tenant_id").doesNotExist());
        mvc.perform(get(path + "/" + id).header("Authorization", ADMIN)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rejects[0].reasonCode").value("INVALID_RECORD"))
                .andExpect(jsonPath("$.rejects[0].count").value(2)).andExpect(jsonPath("$.fileNames[0]").value("claims.json"))
                .andExpect(jsonPath("$.rejects[0].source_reference").doesNotExist());
        for (String target : List.of(path, path + "/" + id)) {
            mvc.perform(get(target).header("Authorization", REVIEWER)).andExpect(status().isForbidden());
        }
        when(business.run(TENANT, id)).thenThrow(new BusinessException(404, "RUN_NOT_FOUND"));
        mvc.perform(get(path + "/" + id).header("Authorization", ADMIN))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RUN_NOT_FOUND"));
    }

    @Test void liveOpenApiDescribesSixOperationsAndTheirBodies() throws Exception {
        var result = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn();
        var paths = mapper.readTree(result.getResponse().getContentAsByteArray()).path("paths");
        for (String route : List.of("members/lookup", "members/search", "worklists/search", "outcomes")) {
            var operation = paths.path("/api/v1/" + route).path("post");
            assertThat(operation.at("/requestBody/content/application~1json/schema/$ref").asText()).isNotBlank();
            assertThat(operation.path("parameters").isMissingNode()).isTrue();
        }
        for (String suffix : List.of("", "/{runId}")) {
            assertThat(paths.path("/api/v1/admin/ingest-runs" + suffix).has("get")).isTrue();
        }
    }

    @Test void productionRequiresCredentialsForReadsAndWrites() throws Exception {
        for (String path : List.of("members/lookup", "members/search", "worklists/search", "outcomes")) {
            mvc.perform(json(path, Map.of())).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(business);
    }
}

