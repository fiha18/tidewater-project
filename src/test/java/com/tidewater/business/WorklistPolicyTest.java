package com.tidewater.business;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class WorklistPolicyTest {
    private static final Instant TODAY = Instant.parse("2026-12-16T00:00:00Z");
    private final WorklistPolicy policy = new WorklistPolicy(Clock.fixed(TODAY, ZoneOffset.UTC), 100, 10, "test");

    private static Map<String, Object> member() {
        return new HashMap<>(Map.of(
                "consent_state", "granted", "attribution_state", "active", "identity_review_state", "clear",
                "phone", "2025550100", "phone_valid", true, "risk_tier", 1));
    }

    @ParameterizedTest
    @CsvSource({"revoked,CONSENT_REVOKED", "unknown,CONSENT_UNKNOWN", ",CONSENT_UNKNOWN"})
    void excludesMembersWithoutConsent(String consent, String reason) {
        var row = member();
        row.put("consent_state", consent);
        assertExcluded(policy.evaluate(row, 1), reason);
    }

    @Test
    void reportsEveryApplicableExclusionBeforeScoring() {
        var row = member();
        row.putAll(Map.of("deceased", true, "attribution_state", "inactive", "identity_review_state", "ambiguous",
                "phone_valid", false, "contact_remediation", true));
        assertExcluded(policy.evaluate(row, 0), "DECEASED", "INACTIVE_ATTRIBUTION", "IDENTITY_REVIEW",
                "INVALID_PHONE", "CONTACT_REMEDIATION", "NO_OPEN_GAPS");
    }

    @Test
    void missingPhoneSuppressesPhoneOutreach() {
        var row = member();
        row.remove("phone");
        assertExcluded(policy.evaluate(row, 2), "INVALID_PHONE");
    }

    @Test
    void wrongNumberRemediationSuppressesPhoneOutreachUntilResolved() {
        var row = member();
        row.put("last_contact_outcome", "wrong_number");
        row.put("contact_remediation", true);
        assertExcluded(policy.evaluate(row, 1), "CONTACT_REMEDIATION");
        row.put("contact_remediation", false);
        assertThat(policy.evaluate(row, 1)).containsEntry("eligible", true);
    }

    private static void assertExcluded(Map<String, Object> decision, String... reasons) {
        assertThat(decision).containsEntry("eligible", false).containsEntry("reasons", List.of(reasons))
                .containsEntry("policyVersion", "test").doesNotContainKeys("score", "contributions");
    }

    @ParameterizedTest
    @CsvSource({"1,1,100,10,140", "2,2,200,20,250", "3,3,300,30,360", "4,1,400,10,440"})
    void explainsRiskGapsAndNeverContactedPoints(int tier, int gaps, int riskPoints, int gapPoints, int total) {
        var row = member();
        row.put("risk_tier", tier);
        assertThat(policy.evaluate(row, gaps)).containsEntry("eligible", true).containsEntry("reasons", List.of())
                .containsEntry("policyVersion", "test").containsEntry("score", total)
                .containsEntry("contributions", Map.of("risk", riskPoints, "gaps", gapPoints, "recency", 30));
    }

    @ParameterizedTest
    @CsvSource({"0,0", "7,0", "8,5", "30,5", "31,15", "60,15", "61,20", "90,20", "91,25"})
    void usesUtcCalendarDaysAtEachRecencyBoundary(int days, int points) {
        var row = member();
        row.put("last_contact_at", Timestamp.from(TODAY.minus(days, ChronoUnit.DAYS).plusSeconds(86399)));
        assertThat(policy.evaluate(row, 1))
                .containsEntry("contributions", Map.of("risk", 100, "gaps", 10, "recency", points));
    }

    @Test
    void ranksEligibleViewsBeforePaginationUsingEveryTieBreaker() {
        var views = List.of(
                view(1, 110, 1, "2026-12-15T09:00:00Z"),
                view(5, 110, 1, "2026-12-01T09:00:00Z"),
                view(4, 110, 1, "2026-12-01T09:00:00Z"),
                view(3, 110, 1, null),
                view(6, 110, 2, "2026-12-15T09:00:00Z"),
                view(2, 120, 1, "2026-12-15T09:00:00Z"),
                Map.<String, Object>of("policy", Map.of("eligible", false)));
        assertThat(MemberBusinessService.rankedWorklist(views.stream(), 6, 0))
                .extracting(row -> row.get("memberId"))
                .containsExactlyElementsOf(List.of(2, 6, 3, 4, 5, 1).stream().map(id -> new UUID(0, id)).toList());
        assertThat(MemberBusinessService.rankedWorklist(views.stream(), 2, 2))
                .extracting(row -> row.get("memberId")).containsExactly(new UUID(0, 3), new UUID(0, 4));
    }

    private static Map<String, Object> view(int id, int score, int gaps, String contact) {
        var row = new HashMap<String, Object>();
        row.put("memberId", new UUID(0, id));
        row.put("policy", Map.of("eligible", true, "score", score));
        row.put("openGaps", List.of("a", "b").subList(0, gaps));
        row.put("lastContactAt", contact == null ? null : Timestamp.from(Instant.parse(contact)));
        return row;
    }

    @Test
    void assessmentProfileUsesTheSnapshotReferenceDate() {
        new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(WorklistPolicy.class).withPropertyValues("spring.profiles.active=assessment")
                .run(context -> {
                    var row = member();
                    row.put("last_contact_at", Instant.parse("2026-12-08T23:59:59Z"));
                    assertThat(context.getBean(WorklistPolicy.class).evaluate(row, 1)).containsEntry("score", 115);
                });
    }

    @Test
    void appliesConfiguredWeightsBandsVersionAndReferenceDate() {
        new ApplicationContextRunner().withUserConfiguration(WorklistPolicy.class)
                .withPropertyValues("app.reference-date=2027-01-03", "app.policy.version=trial",
                        "app.policy.risk-weight=8", "app.policy.gap-weight=4", "app.policy.never-contacted-points=12",
                        "app.policy.recency-points[0]=1", "app.policy.recency-points[3]=9")
                .run(context -> {
                    var configured = context.getBean(WorklistPolicy.class);
                    var row = member();
                    assertThat(configured.evaluate(row, 2)).containsEntry("score", 28).containsEntry("policyVersion", "trial");
                    row.put("last_contact_at", Instant.parse("2026-12-31T23:59:59Z"));
                    assertThat(configured.evaluate(row, 2)).containsEntry("score", 25);
                });
    }
}
