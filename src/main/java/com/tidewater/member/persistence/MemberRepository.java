package com.tidewater.member.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tidewater.business.FactMerge;
import com.tidewater.ingest.domain.SourceMember;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class MemberRepository {
    private final JdbcTemplate db;
    private final ObjectMapper mapper;

    public MemberRepository(JdbcTemplate db) {
        this(db, new ObjectMapper());
    }

    public MemberRepository(JdbcTemplate db, ObjectMapper mapper) {
        this.db = db;
        this.mapper = mapper;
    }

    public List<Map<String, Object>> findByTenant(UUID tenantId) {
        return db.queryForList("SELECT * FROM member WHERE tenant_id=? ORDER BY member_id", tenantId);
    }
    public Map<String, Object> find(UUID tenantId, UUID memberId) {
        var rows = db.queryForList("SELECT * FROM member WHERE tenant_id=? AND member_id=?", tenantId, memberId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public record SnapshotCounts(int inserted, int updated, int unchanged, int ambiguous) {}
    private record Mapping(UUID memberId, boolean inserted, boolean ambiguous, boolean newMapping) {}

    public SnapshotCounts applySnapshot(UUID tenant, LocalDate date, List<SourceMember> members) {
        int inserted = 0, updated = 0, unchanged = 0, ambiguous = 0;
        var ordered = members.stream().sorted(Comparator.comparing(SourceMember::memberId)
                .thenComparing(member -> member.attributes().toString())).toList();
        for (var source : ordered) {
            if (!recordEvent(tenant, source, date)) {
                unchanged++;
                continue;
            }
            var mapping = resolveMapping(tenant, source);
            boolean changed = mergeFacts(tenant, mapping.memberId(), source, date);
            if (mapping.inserted()) inserted++;
            else if (changed || mapping.newMapping()) updated++;
            else unchanged++;
            if (mapping.ambiguous()) ambiguous++;
        }
        return new SnapshotCounts(inserted, updated, unchanged, ambiguous);
    }

    private boolean recordEvent(UUID tenant, SourceMember source, LocalDate date) {
        ObjectNode canonical = mapper.createObjectNode();
        var keys = new TreeSet<String>();
        source.attributes().fieldNames().forEachRemaining(keys::add);
        keys.forEach(key -> canonical.set(key, source.attributes().get(key)));
        String fingerprint = id("quillon|" + date + "|" + canonical).toString();
        return db.update("""
                INSERT INTO source_event(tenant_id,event_id,source_name,event_fingerprint,event_time)
                VALUES (?,?,'quillon',?,?) ON CONFLICT DO NOTHING
                """, tenant, id(tenant + fingerprint), fingerprint,
                Timestamp.from(date.atStartOfDay(ZoneOffset.UTC).toInstant())) == 1;
    }

    private Mapping resolveMapping(UUID tenant, SourceMember source) {
        var mapped = db.queryForList("""
                SELECT member_id FROM source_member_mapping
                WHERE tenant_id=? AND source_name='quillon' AND source_member_key=?
                """, UUID.class, tenant, source.memberId());
        if (!mapped.isEmpty()) return new Mapping(mapped.getFirst(), false, false, false);

        JsonNode fields = source.attributes();
        List<UUID> candidates = List.of();
        if (FactMerge.validPhone(source.phone()) && fields.hasNonNull("birth_year") && fields.hasNonNull("sex")) {
            candidates = db.queryForList("""
                    SELECT member_id FROM member WHERE tenant_id=? AND lower(trim(first_name))=lower(trim(?))
                      AND lower(trim(last_name))=lower(trim(?)) AND facts->>'birth_year'=? AND facts->>'sex'=?
                      AND regexp_replace(phone,'[^0-9]','','g')=?
                    """, UUID.class, tenant, source.firstName(), source.lastName(), fields.get("birth_year").asText(),
                    fields.get("sex").asText(), source.phone().replaceAll("\\D", ""));
        }
        boolean ambiguous = candidates.size() > 1;
        boolean inserted = candidates.size() != 1;
        UUID member = inserted ? id(tenant + "|quillon|" + source.memberId()) : candidates.getFirst();
        if (inserted) {
            db.update("""
                    INSERT INTO member(tenant_id,member_id,source_member_key,identity_review_state) VALUES (?,?,?,?)
                    """, tenant, member, source.memberId(), ambiguous ? "ambiguous" : "clear");
        }
        db.update("""
                INSERT INTO source_member_mapping(tenant_id,source_name,source_member_key,member_id)
                VALUES (?,'quillon',?,?)
                """, tenant, source.memberId(), member);
        return new Mapping(member, inserted, ambiguous, true);
    }

    private boolean mergeFacts(UUID tenant, UUID member, SourceMember source, LocalDate date) {
        var stored = db.queryForMap("""
                SELECT facts,field_provenance,snapshot_date FROM member WHERE tenant_id=? AND member_id=?
                """, tenant, member);
        var old = json(stored.get("facts"));
        var provenance = json(stored.get("field_provenance"));
        var merged = FactMerge.merge(old, provenance, source.attributes(), date);
        var facts = merged.facts();
        var prior = (java.sql.Date) stored.get("snapshot_date");
        if (old.equals(facts) && provenance.equals(merged.provenance()) && prior != null
                && !date.isAfter(prior.toLocalDate())) return false;

        String phone = facts.path("phone").asText(null);
        String contact = facts.path("last_contact_at").asText(null);
        String outcome = facts.path("last_contact_outcome").asText(null);
        db.update("""
                UPDATE member SET facts=?::jsonb,field_provenance=?::jsonb,first_name=?,last_name=?,phone=?,
                    phone_valid=?,consent_state=?,deceased=?,care_manager=?,risk_tier=?,last_contact_at=?,
                    last_contact_outcome=?,contact_remediation=?,snapshot_date=GREATEST(snapshot_date,?),updated_at=now()
                WHERE tenant_id=? AND member_id=?
                """, facts.toString(), merged.provenance().toString(), facts.path("first_name").asText(null),
                facts.path("last_name").asText(null), phone, FactMerge.validPhone(phone),
                facts.path("outreach_consent").asText("unknown"), facts.hasNonNull("deceased_date"),
                facts.path("care_manager").asText(null), facts.hasNonNull("risk_tier") ? facts.get("risk_tier").asInt() : null,
                contact == null ? null : Timestamp.from(Instant.parse(contact)), outcome, "wrong_number".equals(outcome),
                date, tenant, member);
        if (source.attributes().hasNonNull("open_gaps")) {
            LocalDate gapDate = Instant.parse(merged.provenance().path("open_gaps").path("eventTime").asText())
                    .atZone(ZoneOffset.UTC).toLocalDate();
            applyGaps(tenant, member, facts.path("open_gaps"), gapDate);
        }
        return true;
    }

    private void applyGaps(UUID tenant, UUID member, JsonNode openGaps, LocalDate gapDate) {
        db.update("""
                UPDATE care_gap SET status='closed',snapshot_date=? WHERE tenant_id=? AND member_id=? AND snapshot_date < ?
                """, gapDate, tenant, member, gapDate);
        var gaps = new TreeSet<String>();
        openGaps.forEach(gap -> gaps.add(gap.asText()));
        for (String gap : gaps) {
            db.update("""
                    INSERT INTO care_gap(tenant_id,gap_id,member_id,measure_key,status,snapshot_date)
                    VALUES (?,?,?,?,'open',?) ON CONFLICT (tenant_id,member_id,measure_key)
                    DO UPDATE SET status='open',snapshot_date=EXCLUDED.snapshot_date
                    WHERE care_gap.snapshot_date<=EXCLUDED.snapshot_date AND NOT (care_gap.status='closed'
                        AND care_gap.provenance->>'source'='claim' AND care_gap.snapshot_date>=EXCLUDED.snapshot_date)
                    """, tenant, id(tenant + "|" + member + "|" + gap), member, gap, gapDate);
        }
    }

    private ObjectNode json(Object stored) {
        try {
            return (ObjectNode) mapper.readTree(stored.toString());
        } catch (JsonProcessingException invalidState) {
            throw new IllegalStateException("INVALID_STORED_STATE");
        }
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
