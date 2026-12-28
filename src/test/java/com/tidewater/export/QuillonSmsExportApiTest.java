package com.tidewater.export;

import com.tidewater.security.SecurityConfiguration;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig(QuillonSmsExportApiTest.Config.class)
@TestPropertySource(properties = {
        "REVIEWER_API_TOKEN=reviewer-test-token-01234567890123456789",
        "ADMIN_API_TOKEN=admin-test-token-01234567890123456789012",
        "API_TENANT_ID=11111111-1111-1111-1111-111111111111"})
class QuillonSmsExportApiTest {
    private static final String PATH = "/api/v1/admin/exports/quillon-sms";
    private static final String ADMIN = "Bearer admin-test-token-01234567890123456789012";
    private static final String REVIEWER = "Bearer reviewer-test-token-01234567890123456789";

    @Configuration
    @EnableWebMvc
    @Import(SecurityConfiguration.class)
    @ComponentScan("com.tidewater.export.api")
    static class Config {}

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @MockitoBean QuillonSmsExportService service;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
    }

    @Test
    void adminDownloadsUtf8AttachmentForAuthenticatedTenant() throws Exception {
        var tenant = UUID.fromString("11111111-1111-1111-1111-111111111111");
        var bytes = "recipient_ref,phone_e164,language,template_id,first_name\r\n".getBytes(StandardCharsets.UTF_8);
        when(service.export(tenant, LocalDate.of(2024, 2, 29))).thenReturn(
                new QuillonSmsExportService.CsvExport(bytes, "tidewater_sms_20240229.csv", 0, 3));

        mvc.perform(get(PATH).param("date", "2024-02-29").header("Authorization", ADMIN)
                        .param("tenantId", UUID.randomUUID().toString()).header("X-Tenant-ID", UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"tidewater_sms_20240229.csv\""))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void deniesAnonymousAndReviewerBeforeExport() throws Exception {
        mvc.perform(get(PATH).param("date", "2026-12-09")).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).param("date", "2026-12-09").header("Authorization", REVIEWER))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void requiresAnExactAndValidCalendarDate() throws Exception {
        mvc.perform(get(PATH).header("Authorization", ADMIN)).andExpect(status().isBadRequest());
        for (String invalid : List.of("", "20261209", "2026-2-09", "2026-02-29", "2026-13-01",
                "2026-12-09T12:00:00", "+12026-12-09")) {
            mvc.perform(get(PATH).header("Authorization", ADMIN).param("date", invalid))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void returnsControlledErrorWhenTemplatesAreMissing() throws Exception {
        when(service.export(UUID.fromString("11111111-1111-1111-1111-111111111111"), LocalDate.of(2026, 12, 9)))
                .thenThrow(new QuillonSmsExportService.TemplateConfigurationException());

        mvc.perform(get(PATH).param("date", "2026-12-09").header("Authorization", ADMIN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("{\"code\":\"EXPORT_NOT_CONFIGURED\"}"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }
}
