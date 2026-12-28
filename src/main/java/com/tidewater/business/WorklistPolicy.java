package com.tidewater.business;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;

@Component
@EnableConfigurationProperties(WorklistPolicyProperties.class)
public class WorklistPolicy {
    private final Clock clock;
    private final WorklistPolicyProperties properties;

    @Autowired
    public WorklistPolicy(Clock clock, WorklistPolicyProperties properties) {
        this.clock = clock.withZone(ZoneOffset.UTC);
        this.properties = properties;
    }

    public WorklistPolicy(Clock clock, int riskWeight, int gapWeight, String version) {
        this(clock, new WorklistPolicyProperties(version, riskWeight, gapWeight, 30, null));
    }

    public WorklistPolicy(String date, int riskWeight, int gapWeight, String version) {
        this(worklistClock(date), riskWeight, gapWeight, version);
    }

    @Bean
    static Clock worklistClock(@Value("${app.reference-date:}") String date) {
        if (date.isBlank()) return Clock.systemUTC();
        Instant midnight = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant();
        return Clock.fixed(midnight, ZoneOffset.UTC);
    }

    public Map<String, Object> evaluate(Map<String, Object> member, int openGaps) {
        var reasons = exclusionReasons(member, openGaps);
        if (!reasons.isEmpty()) {
            return Map.of("eligible", false, "reasons", reasons, "policyVersion", properties.version());
        }

        int risk = member.get("risk_tier") instanceof Number tier ? tier.intValue() * properties.riskWeight() : 0;
        int gaps = openGaps * properties.gapWeight();
        int recency = recencyPoints(member.get("last_contact_at"));
        return Map.of("eligible", true, "reasons", reasons, "policyVersion", properties.version(),
                "score", risk + gaps + recency, "contributions", Map.of("risk", risk, "gaps", gaps, "recency", recency));
    }

    private static List<String> exclusionReasons(Map<String, Object> member, int openGaps) {
        var reasons = new ArrayList<String>();
        Object consent = member.get("consent_state");
        if (!"granted".equals(consent)) {
            reasons.add("revoked".equals(consent) ? "CONSENT_REVOKED" : "CONSENT_UNKNOWN");
        }
        if (Boolean.TRUE.equals(member.get("deceased"))) reasons.add("DECEASED");
        if (!"active".equals(member.get("attribution_state"))) reasons.add("INACTIVE_ATTRIBUTION");
        if ("ambiguous".equals(member.get("identity_review_state"))) reasons.add("IDENTITY_REVIEW");
        if (!Boolean.TRUE.equals(member.get("phone_valid")) || !(member.get("phone") instanceof String phone)
                || phone.isBlank()) reasons.add("INVALID_PHONE");
        if (Boolean.TRUE.equals(member.get("contact_remediation"))) reasons.add("CONTACT_REMEDIATION");
        if (openGaps == 0) reasons.add("NO_OPEN_GAPS");
        return reasons;
    }

    private int recencyPoints(Object contact) {
        if (contact == null) return properties.neverContactedPoints();
        Instant instant = contact instanceof Timestamp timestamp ? timestamp.toInstant() : (Instant) contact;
        long days = ChronoUnit.DAYS.between(instant.atZone(ZoneOffset.UTC).toLocalDate(), LocalDate.now(clock));
        return properties.recencyPoints().floorEntry(Math.max(0L, days)).getValue();
    }
}
