package com.tidewater.member.merge;

import com.tidewater.ingest.domain.SourceMember;
import com.tidewater.member.domain.MemberRecord;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.Objects;

public final class IdentityResolver {
    public enum Kind { MATCH, NEW, AMBIGUOUS }
    public record IdentityResolution(Kind kind, Optional<MemberRecord> member) {}

    public IdentityResolution resolve(SourceMember source, UUID tenantId, List<MemberRecord> members) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(tenantId, "tenantId is required");
        Objects.requireNonNull(members, "members");
        var scoped = members.stream().filter(m -> tenantId.equals(m.tenantId())).toList();
        if (source.memberId() != null && !source.memberId().isBlank()) {
            var exact = scoped.stream().filter(m -> source.memberId().equals(m.sourceMemberKey())).toList();
            if (exact.size() == 1) return new IdentityResolution(Kind.MATCH, Optional.of(exact.get(0)));
            if (exact.size() > 1) return new IdentityResolution(Kind.AMBIGUOUS, Optional.empty());
        }
        String name = normalize(source.firstName()) + "|" + normalize(source.lastName());
        String phone = normalizePhone(source.phone());
        if (phone == null) return new IdentityResolution(Kind.NEW, Optional.empty());
        var phoneMatches = scoped.stream().filter(m -> phone.equals(normalizePhone(m.phone()))).toList();
        var candidates = phoneMatches.stream().filter(m -> (normalize(m.firstName()) + "|" + normalize(m.lastName())).equals(name)).toList();
        if (phoneMatches.size() > 1 && !candidates.isEmpty())
            return new IdentityResolution(Kind.AMBIGUOUS, Optional.empty());
        if (candidates.size() > 1) return new IdentityResolution(Kind.AMBIGUOUS, Optional.empty());
        if (candidates.size() == 1) return new IdentityResolution(Kind.MATCH, Optional.of(candidates.get(0)));
        return new IdentityResolution(Kind.NEW, Optional.empty());
    }

    private String normalize(String value) { return value == null ? "" : value.trim().toLowerCase(Locale.ROOT); }
    private String normalizePhone(String value) {
        if (value == null || value.isBlank()) return null;
        String digits = value.replaceAll("\\D", "");
        return digits.length() < 7 ? null : digits;
    }
}
