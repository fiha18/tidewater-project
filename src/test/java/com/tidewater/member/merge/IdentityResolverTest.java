package com.tidewater.member.merge;

import com.tidewater.ingest.domain.SourceMember;
import com.tidewater.member.domain.MemberRecord;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class IdentityResolverTest {
    private final IdentityResolver resolver = new IdentityResolver();

    @Test
    void matchesExactSourceKeyBeforeOtherFields() {
        MemberRecord member = member("source-1", "Ada", "Lovelace", "5551234567");

        var result = resolver.resolve(new SourceMember("source-1", "Other", "Name", "0000000000"), List.of(member));

        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.MATCH);
        assertThat(result.member()).contains(member);
    }

    @Test
    void matchesUniqueNormalizedNameAndPhone() {
        MemberRecord member = member(null, "Ada", "Lovelace", "+1 (555) 123-4567");

        var result = resolver.resolve(new SourceMember(null, " ada ", "LOVELACE", "15551234567"), List.of(member));

        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.MATCH);
    }

    @Test
    void sharedPhoneDoesNotForceMatch() {
        var members = List.of(member(null, "Ada", "One", "5551234567"), member(null, "Bob", "Two", "5551234567"));

        var result = resolver.resolve(new SourceMember(null, "New", "Person", "5551234567"), members);

        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.NEW);
    }

    @Test
    void multipleNameAndPhoneCandidatesAreAmbiguous() {
        var members = List.of(member(null, "Ada", "Lovelace", "5551234567"), member(null, "Ada", "Lovelace", "5551234567"));

        var result = resolver.resolve(new SourceMember(null, "Ada", "Lovelace", "5551234567"), members);

        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.AMBIGUOUS);
    }

    @Test
    void malformedPhoneCannotMatch() {
        var result = resolver.resolve(new SourceMember(null, "Ada", "Lovelace", "not-a-phone"),
                List.of(member(null, "Ada", "Lovelace", "not-a-phone")));
        assertThat(result.kind()).isEqualTo(IdentityResolver.Kind.NEW);
    }

    private MemberRecord member(String key, String first, String last, String phone) {
        return new MemberRecord(UUID.randomUUID(), UUID.randomUUID(), key, first, last, phone, true,
                com.tidewater.member.domain.ConsentState.GRANTED, false,
                com.tidewater.member.domain.AttributionState.ACTIVE, null);
    }
}
