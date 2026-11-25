package com.spaflow.tenant.adapter.out.persistence;

import com.spaflow.tenant.application.port.out.TenantAccessAuditPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Repository
public class JdbcTenantAccessAuditAdapter
        implements TenantAccessAuditPort {

    private final JdbcTemplate jdbcTemplate;

    public JdbcTenantAccessAuditAdapter(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordReconciliation(
            UUID actorUserId,
            UUID tenantId
    ) {
        jdbcTemplate.update(
                """
                        INSERT INTO access_audit_events (
                            id,
                            actor_user_id,
                            tenant_id,
                            action,
                            details,
                            created_at
                        )
                        VALUES (
                            ?,
                            ?,
                            ?,
                            ?,
                            CAST(? AS jsonb),
                            NOW()
                        )
                        """,
                UUID.randomUUID(),
                actorUserId,
                tenantId,
                "TENANT_RBAC_RECONCILED",
                "{\"source\":\"platform_admin\",\"operation\":\"provision\"}"
        );
    }
}
