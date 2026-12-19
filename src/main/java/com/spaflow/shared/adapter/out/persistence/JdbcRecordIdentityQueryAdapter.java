package com.spaflow.shared.adapter.out.persistence;

import com.spaflow.shared.application.port.out.RecordIdentityQueryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcRecordIdentityQueryAdapter implements RecordIdentityQueryPort {
    private static final int BATCH_SIZE = 500;
    private final NamedParameterJdbcTemplate jdbc;

    public JdbcRecordIdentityQueryAdapter(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    @Override
    public Map<UUID, Identity> platformUsers(Collection<UUID> authorizedUserIds) {
        return find("SELECT id, record_number, full_name AS display_name FROM users",
                null, authorizedUserIds);
    }

    @Override
    public Map<UUID, Identity> platformTenants(Collection<UUID> authorizedTenantIds) {
        return find("SELECT id, record_number, name AS display_name FROM tenants",
                null, authorizedTenantIds);
    }

    @Override
    public Map<UUID, Identity> tenantCustomers(UUID tenantId, Collection<UUID> authorizedCustomerIds) {
        return find("SELECT id, record_number, full_name AS display_name FROM customers",
                Objects.requireNonNull(tenantId), authorizedCustomerIds);
    }

    private Map<UUID, Identity> find(String select, UUID tenantId, Collection<UUID> authorizedIds) {
        var ids = Objects.requireNonNull(authorizedIds).stream()
                .filter(Objects::nonNull).distinct().toList();
        Map<UUID, Identity> result = new LinkedHashMap<>();
        String sql = select + " WHERE id IN (:ids)"
                + (tenantId == null ? "" : " AND tenant_id = :tenantId");
        for (int offset = 0; offset < ids.size(); offset += BATCH_SIZE) {
            var batch = ids.subList(offset, Math.min(ids.size(), offset + BATCH_SIZE));
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("ids", batch);
            if (tenantId != null) params.put("tenantId", tenantId);
            jdbc.query(sql, params, rs -> {
                var id = rs.getObject("id", UUID.class);
                long number = rs.getLong("record_number");
                if (rs.wasNull() || number <= 0) {
                    throw new IllegalStateException("Invalid business record number");
                }
                if (result.put(id, new Identity(Long.toString(number),
                        rs.getString("display_name"))) != null) {
                    throw new IllegalStateException("Duplicate business identity");
                }
            });
        }
        return Map.copyOf(result);
    }
}
