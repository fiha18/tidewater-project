package com.tidewater.export;

import com.tidewater.business.TenantTransactions;
import com.tidewater.persistence.MemberIngestFixture;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;

class QuillonSmsExportTest extends MemberIngestFixture {
    private static final LocalDate DATE = LocalDate.of(2026, 12, 9);
    private static final String HEADER = "recipient_ref,phone_e164,language,template_id,first_name\r\n";
    private static final String PHONE = "(909) 555-0142";
    private final UUID other = UUID.randomUUID();
    private QuillonSmsExportService service;

    @BeforeEach
    void setUpExport() {
        for (UUID id : List.of(tenant, other)) {
            db.update("INSERT INTO tenant(tenant_id, tenant_key, display_name) VALUES (?, ?, 'Test')",
                    id, id.toString());
        }
        var tx = new TenantTransactions(db, new DataSourceTransactionManager(db.getDataSource()));
        service = new QuillonSmsExportService(db, tx, "test-template-en", "test-template-es");
    }

    @Test
    void exportsOnlyTenantRecipientsInStableOrderWithEscapedUtf8Fields() {
        UUID first = new UUID(0, 1);
        UUID last = new UUID(-1, -1);
        add(tenant, last, "granted", false, "+19095550143", true, "es", null);
        add(tenant, first, "granted", false, PHONE, true, "en", "María, \"Sol\"\nLuz");
        add(other, UUID.randomUUID(), "granted", false, PHONE, true, "en", "Other");

        var file = service.export(tenant, DATE);
        String expected = HEADER + first + ",+19095550142,en,test-template-en,\"María, \"\"Sol\"\"\nLuz\"\r\n"
                + last + ",+19095550143,es,test-template-es,\r\n";
        assertThat(file.bytes()).isEqualTo(expected.getBytes(StandardCharsets.UTF_8));
        assertThat(service.export(tenant, DATE).bytes()).isEqualTo(file.bytes());
        assertThat(file.filename()).isEqualTo("tidewater_sms_20261209.csv");
        assertThat(file.rowCount()).isEqualTo(2);
        assertThat(file.excludedCount()).isZero();
    }

    @Test
    void excludesRevokedAndDeceasedButKeepsUnknownConsent() {
        for (String consent : List.of("granted", "revoked", "unknown")) {
            add(tenant, UUID.randomUUID(), consent, true, PHONE, true, "en", null);
        }
        for (String consent : List.of("revoked", "unknown")) {
            add(tenant, UUID.randomUUID(), consent, false, PHONE, true, "en", null);
        }
        var file = service.export(tenant, DATE);
        assertThat(file.rowCount()).isEqualTo(1);
        assertThat(file.excludedCount()).isEqualTo(4);
    }

    @Test
    void excludesUnsupportedOrMissingLanguages() {
        for (String language : new String[]{"fr", "", null}) {
            add(tenant, UUID.randomUUID(), "granted", false, PHONE, true, language, null);
        }
        assertHeaderOnly(3);
    }

    @Test
    void excludesMissingUnverifiedMalformedAndZeroPhones() {
        String[] malformed = {null, "", "123", "000-000-0000", "+10000000000", "909abc5550142",
                "90+95550142", "9095550142 ext 3", "(909555-0142"};
        for (String phone : malformed) {
            add(tenant, UUID.randomUUID(), "granted", false, phone, true, "en", null);
        }
        add(tenant, UUID.randomUUID(), "granted", false, PHONE, false, "en", null);
        add(tenant, UUID.randomUUID(), "granted", false, PHONE, null, "en", null);
        assertHeaderOnly(malformed.length + 2);
    }

    @Test
    void excludesKnownWrongNumbersPendingRemediation() {
        UUID member = UUID.randomUUID();
        add(tenant, member, "granted", false, PHONE, true, "en", null);
        db.update("UPDATE member SET contact_remediation = true WHERE tenant_id = ? AND member_id = ?", tenant, member);
        assertHeaderOnly(1);
    }

    @Test
    void requiresAnOpenSupportedGap() {
        UUID noGap = UUID.randomUUID();
        addWithoutGap(tenant, noGap, "unknown", false, PHONE, true, "en", null);
        UUID closed = UUID.randomUUID();
        add(tenant, closed, "unknown", false, PHONE, true, "en", null);
        db.update("UPDATE care_gap SET status='closed' WHERE tenant_id=? AND member_id=?", tenant, closed);
        UUID unsupported = UUID.randomUUID();
        add(tenant, unsupported, "unknown", false, PHONE, true, "en", null);
        db.update("UPDATE care_gap SET measure_key='OTHER' WHERE tenant_id=? AND member_id=?", tenant, unsupported);
        assertHeaderOnly(3);
    }

    @Test
    void rejectsExportWhenTemplateConfigurationIsMissing() {
        var missing = new QuillonSmsExportService(db,
                new TenantTransactions(db, new DataSourceTransactionManager(db.getDataSource())), "", "test-es");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> missing.export(tenant, DATE))
                .isInstanceOf(QuillonSmsExportService.TemplateConfigurationException.class);
    }

    private void assertHeaderOnly(int excluded) {
        var file = service.export(tenant, DATE);
        assertThat(file.bytes()).isEqualTo(HEADER.getBytes(StandardCharsets.UTF_8));
        assertThat(file.rowCount()).isZero();
        assertThat(file.excludedCount()).isEqualTo(excluded);
    }

    private void add(UUID owner, UUID member, String consent, boolean deceased, String phone,
                     Boolean valid, String language, String firstName) {
        db.update("""
                INSERT INTO member(tenant_id, member_id, consent_state, deceased, phone, phone_valid, facts, first_name)
                VALUES (?, ?, ?, ?, ?, ?, jsonb_build_object('preferred_language', ?::text), ?)
                """, owner, member, consent, deceased, phone, valid, language, firstName);
        db.update("""
                INSERT INTO care_gap(tenant_id, gap_id, member_id, measure_key, status)
                VALUES (?, ?, ?, 'GSD', 'open')
                """, owner, UUID.randomUUID(), member);
    }

    private void addWithoutGap(UUID owner, UUID member, String consent, boolean deceased, String phone,
                               Boolean valid, String language, String firstName) {
        db.update("""
                INSERT INTO member(tenant_id, member_id, consent_state, deceased, phone, phone_valid, facts, first_name)
                VALUES (?, ?, ?, ?, ?, ?, jsonb_build_object('preferred_language', ?::text), ?)
                """, owner, member, consent, deceased, phone, valid, language, firstName);
    }
}
