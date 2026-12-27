package com.tidewater.member.persistence;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class MemberRepository {
    private final JdbcTemplate db;
    public MemberRepository(JdbcTemplate db) { this.db = db; }
    public List<Map<String, Object>> findByTenant(UUID tenantId) {
        return db.queryForList("SELECT * FROM member WHERE tenant_id=? ORDER BY member_id", tenantId);
    }
    public Map<String, Object> find(UUID tenantId, UUID memberId) {
        var rows = db.queryForList("SELECT * FROM member WHERE tenant_id=? AND member_id=?", tenantId, memberId);
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
