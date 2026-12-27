package com.tidewater.member.merge;

import com.tidewater.ingest.domain.SourceMember;
import com.tidewater.member.domain.MemberRecord;
import com.tidewater.member.domain.AttributionState;
import com.tidewater.member.domain.ConsentState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class IdentityResolverTest {
    private final IdentityResolver resolver = new IdentityResolver();

    @Test
    void matchesExactSourceKeyBeforeOtherFields() {
        MemberRecord member = member("source-1", "Ada", "Lovelace", "5551234567");

        var result = resolver.resolve(new SourceMember("source-1", "Other", "Name", "0000000000"), member.tenantId(), List.of(member));

        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.MATCH);
        assertThat(result.member()).contains(member);
    }

    @Test
    void matchesUniqueNormalizedNameAndPhoneWhenPhoneIsNotShared() {
        MemberRecord member = member(null, "Ada", "Lovelace", "+1 (555) 123-4567");

        var result = resolver.resolve(new SourceMember(null, " ada ", "LOVELACE", "15551234567"), member.tenantId(), List.of(member));

        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.MATCH);
        assertThat(result.member()).contains(member);
    }

    @Test
    void sharedPhoneDoesNotForceMatch() {
        var members = List.of(member(null, "Ada", "One", "5551234567"), member(null, "Bob", "Two", "5551234567"));

        var result = resolver.resolve(new SourceMember(null, "New", "Person", "5551234567"), members.get(0).tenantId(), members);

        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.NEW);
    }

    @Test
    void multipleNameAndPhoneCandidatesAreAmbiguous() {
        var members = List.of(member(null, "Ada", "Lovelace", "5551234567"), member(null, "Ada", "Lovelace", "5551234567"));

        var result = resolver.resolve(new SourceMember(null, "Ada", "Lovelace", "5551234567"), members.get(0).tenantId(), members);

        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.AMBIGUOUS);
    }

    @Test
    void malformedPhoneCannotMatch() {
        var member = member(null, "Ada", "Lovelace", "not-a-phone");
        var result = resolver.resolve(new SourceMember(null, "Ada", "Lovelace", "not-a-phone"), member.tenantId(), List.of(member));
        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.NEW);
    }

    @Test
    void sharedPhoneWithMatchingNameRemainsAmbiguous() {
        var first = member(null, "Ada", "Lovelace", "5551234567");
        var second = new MemberRecord(UUID.randomUUID(), first.tenantId(), null, "Bob", "Other", "5551234567", true,
                ConsentState.GRANTED, false, AttributionState.ACTIVE, null);
        var result = resolver.resolve(new SourceMember(null, "Ada", "Lovelace", "5551234567"), first.tenantId(), List.of(second, first));
        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.AMBIGUOUS);
    }

    @Test
    void tenantIsolationPreventsCrossTenantMatch() {
        var member = member(null, "Ada", "Lovelace", "5551234567");
        var otherTenant = new MemberRecord(UUID.randomUUID(), UUID.randomUUID(), null, "Ada", "Lovelace", "5551234567", true,
                ConsentState.GRANTED, false, AttributionState.ACTIVE, null);
        var isolatedTenant = UUID.randomUUID();
        var result = resolver.resolve(new SourceMember(null, "Ada", "Lovelace", "5551234567"), isolatedTenant, List.of(member, otherTenant));
        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.NEW);
    }

    @Test
    void uniqueMatchIsStableAcrossCandidatePermutation() {
        var match = member(null, "Ada", "Lovelace", "5551234567");
        var unrelated = member(null, "Bob", "Other", "5557654321");
        var source = new SourceMember(null, "ADA", "lovelace", "(555) 123-4567");
        var first = resolver.resolve(source, match.tenantId(), List.of(match, unrelated));
        var second = resolver.resolve(source, match.tenantId(), List.of(unrelated, match));
        assertThat(first.kind()).isEqualTo(IdentityResolver.Kind.MATCH);
        assertThat(second.kind()).isEqualTo(IdentityResolver.Kind.MATCH);
        assertThat(first.member()).contains(match);
        assertThat(second.member()).contains(match);
    }

    private MemberRecord member(String key, String first, String last, String phone) {
        return new MemberRecord(UUID.randomUUID(), TEST_TENANT, key, first, last, phone, true,
                com.tidewater.member.domain.ConsentState.GRANTED, false,
                com.tidewater.member.domain.AttributionState.ACTIVE, null);
    }
    private static final UUID TEST_TENANT = UUID.randomUUID();
}
