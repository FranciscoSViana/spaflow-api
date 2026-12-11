package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerAccountLinkAuditPort;
import com.spaflow.customer.domain.model.CustomerAccountLinkAudit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Objects;

@Repository
public class JdbcCustomerAccountLinkAuditAdapter
        implements CustomerAccountLinkAuditPort {

    private final JdbcTemplate jdbcTemplate;

    public JdbcCustomerAccountLinkAuditAdapter(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(
            CustomerAccountLinkAudit event
    ) {

        Objects.requireNonNull(event);

        int affected = jdbcTemplate.update(
                """
                        INSERT INTO customer_account_link_audit
                        (
                            id,
                            user_id,
                            tenant_id,
                            customer_id,
                            event_type,
                            proof_type,
                            occurred_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                event.id(),
                event.userId(),
                event.tenantId(),
                event.customerId(),
                event.eventType().name(),
                event.proofType().name(),
                Timestamp.from(event.occurredAt())
        );

        if (affected != 1) {

            throw new IllegalStateException(
                    "Não foi possível registrar "
                            + "a auditoria do vínculo."
            );
        }
    }
}
