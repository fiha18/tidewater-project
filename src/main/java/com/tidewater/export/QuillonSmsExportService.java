package com.tidewater.export;

import com.tidewater.business.TenantTransactions;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QuillonSmsExportService {
    private static final String HEADER = "recipient_ref,phone_e164,language,template_id,first_name\r\n";
    // The golden member feed accepts national numbers and numbers with country code 1.
    private static final Pattern PHONE = Pattern.compile(
            "(?:\\+?1[ .-]?)?(?:\\(([2-9][0-9]{2})\\)|([2-9][0-9]{2}))[ .-]?([2-9][0-9]{2})[ .-]?([0-9]{4})");
    private static final String RECIPIENTS = """
            SELECT member_id, phone, facts->>'preferred_language' AS language, first_name
            FROM member
            WHERE tenant_id = ? AND consent_state <> 'revoked' AND NOT deceased
              AND phone_valid AND NOT contact_remediation AND facts->>'preferred_language' IN ('en', 'es')
              AND EXISTS (SELECT 1 FROM care_gap g WHERE g.tenant_id = member.tenant_id
                         AND g.member_id = member.member_id AND g.status = 'open'
                         AND g.measure_key IN ('GSD', 'COL-E', 'CBP'))
            ORDER BY member_id
            """;

    private final JdbcTemplate db;
    private final TenantTransactions transactions;
    private final String englishTemplate;
    private final String spanishTemplate;

    public QuillonSmsExportService(JdbcTemplate db, TenantTransactions transactions,
            @Value("${app.quillon.sms.template-id.en}") String englishTemplate,
            @Value("${app.quillon.sms.template-id.es}") String spanishTemplate) {
        this.db = db;
        this.transactions = transactions;
        this.englishTemplate = csvField(englishTemplate);
        this.spanishTemplate = csvField(spanishTemplate);
    }

    public record CsvExport(byte[] bytes, String filename, long rowCount, long excludedCount) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CsvExport export(UUID tenantId, LocalDate exportDate) {
        if (englishTemplate.isBlank() || spanishTemplate.isBlank()) {
            throw new TemplateConfigurationException();
        }
        return transactions.run(tenantId, () -> {
            long total = db.queryForObject("SELECT count(*) FROM member WHERE tenant_id = ?", Long.class, tenantId);
            return db.query(RECIPIENTS, rs -> {
                var csv = new StringBuilder(HEADER);
                long rows = 0;
                while (rs.next()) {
                    String phone = normalizePhone(rs.getString("phone"));
                    if (phone == null) continue;
                    String language = rs.getString("language");
                    String template = "es".equals(language) ? spanishTemplate : englishTemplate;
                    csv.append(rs.getString("member_id")).append(',').append(phone).append(',')
                            .append(language).append(',').append(template).append(',')
                            .append(csvField(rs.getString("first_name"))).append("\r\n");
                    rows++;
                }
                String filename = "tidewater_sms_" + exportDate.format(DateTimeFormatter.BASIC_ISO_DATE) + ".csv";
                return new CsvExport(csv.toString().getBytes(StandardCharsets.UTF_8), filename, rows, total - rows);
            }, tenantId);
        });
    }

    public static final class TemplateConfigurationException extends RuntimeException {
        public TemplateConfigurationException() {
            super("Quillon SMS templates are not configured");
        }
    }

    private static String normalizePhone(String raw) {
        if (raw == null) return null;
        var match = PHONE.matcher(raw.strip());
        if (!match.matches()) return null;
        String area = match.group(1) == null ? match.group(2) : match.group(1);
        return "+1" + area + match.group(3) + match.group(4);
    }

    private static String csvField(String value) {
        if (value == null || value.isBlank()) return "";
        if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
