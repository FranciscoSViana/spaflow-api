package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerLinkAdministratorPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcCustomerLinkAdministratorAdapter
        implements CustomerLinkAdministratorPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerLinkAdministratorAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean canAuthorize(
            UUID administratorUserId,
            UUID tenantId
    ) {

        return !jdbc.query(
                """
                        SELECT tm.user_id
                          FROM tenant_memberships tm
                          JOIN users u
                            ON u.id = tm.user_id
                          JOIN tenants t
                            ON t.id = tm.tenant_id
                         WHERE tm.user_id = ?
                           AND tm.tenant_id = ?
                           AND tm.role = 'TENANT_OWNER'
                           AND tm.status = 'ACTIVE'
                           AND u.status = 'ACTIVE'
                           AND u.email_verified_at IS NOT NULL
                           AND t.status IN ('ACTIVE', 'TRIAL')
                         FOR SHARE OF tm
                        """,
                (rs, rowNum) ->
                        rs.getObject("user_id", UUID.class),
                administratorUserId,
                tenantId
        ).isEmpty();
    }
}
