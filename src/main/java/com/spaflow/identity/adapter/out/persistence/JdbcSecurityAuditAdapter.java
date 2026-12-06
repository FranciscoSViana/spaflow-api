package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.exception.SecurityAuditPersistenceException;
import com.spaflow.identity.application.port.out.SecurityAuditPort;
import com.spaflow.identity.domain.model.SecurityAuditEvent;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Repository
public class JdbcSecurityAuditAdapter implements SecurityAuditPort {

    private final JdbcTemplate jdbc;

    public JdbcSecurityAuditAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(
            propagation = Propagation.MANDATORY
    )
    public void record(SecurityAuditEvent event) {

        Objects.requireNonNull(event, "event");

        try {

            jdbc.update(
                    """
                            INSERT INTO security_audit_events (
                                id,
                                user_id,
                                tenant_id,
                                event_type,
                                outcome,
                                ip_address,
                                user_agent,
                                created_at
                            )
                            VALUES (
                                ?,
                                ?,
                                ?,
                                ?,
                                ?,
                                CAST(? AS inet),
                                ?,
                                clock_timestamp()
                            )
                            """,
                    event.id(),
                    event.userId(),
                    event.tenantId(),
                    event.eventType().name(),
                    event.outcome().name(),
                    event.ipAddress(),
                    event.userAgent()
            );

        } catch (DataAccessException exception) {

            throw new SecurityAuditPersistenceException(
                    exception
            );
        }
    }
}
