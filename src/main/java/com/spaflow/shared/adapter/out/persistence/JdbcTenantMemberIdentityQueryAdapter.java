package com.spaflow.shared.adapter.out.persistence;

import com.spaflow.shared.application.port.out.TenantMemberIdentityQueryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcTenantMemberIdentityQueryAdapter implements TenantMemberIdentityQueryPort {

    private static final int BATCH_SIZE = 500;
    private final NamedParameterJdbcTemplate jdbc;

    public JdbcTenantMemberIdentityQueryAdapter(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    @Override
    public Map<UUID, MemberIdentity> findByUserIds(UUID tenantId, Collection<UUID> userIds) {
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(userIds);
        List<UUID> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        Map<UUID, MemberIdentity> identities = new LinkedHashMap<>();

        // Preserve the identity of historical actors, even when their membership
        // is suspended or revoked. Never search users outside the tenant.
        for (int offset = 0; offset < ids.size(); offset += BATCH_SIZE) {
            var batch = new ArrayList<>(ids.subList(offset, Math.min(ids.size(), offset + BATCH_SIZE)));
            jdbc.query("""
                    SELECT m.user_id, m.record_number, u.full_name
                    FROM tenant_memberships m
                    JOIN users u ON u.id = m.user_id
                    WHERE m.tenant_id = :tenantId
                      AND m.user_id IN (:ids)
                    """,
                    Map.of("tenantId", tenantId, "ids", batch),
                    rs -> {
                        UUID id = rs.getObject("user_id", UUID.class);
                        long number = rs.getLong("record_number");
                        if (rs.wasNull() || number <= 0) {
                            throw new IllegalStateException("Invalid member record number");
                        }
                        var identity = new MemberIdentity(Long.toString(number), rs.getString("full_name"));
                        if (identities.put(id, identity) != null) {
                            throw new IllegalStateException("Duplicate tenant membership");
                        }
                    });
        }

        return Map.copyOf(identities);
    }
}
