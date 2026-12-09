package com.spaflow.dashboard.adapter.out.persistence;

import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcDashboardTenantQueryAdapter
        implements DashboardTenantQueryPort {

    private final JdbcClient jdbc;

    public JdbcDashboardTenantQueryAdapter(
            JdbcClient jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public Optional<ZoneId> findTimezone(
            UUID tenantId
    ) {

        Objects.requireNonNull(tenantId);

        return jdbc.sql(
                        """
                                SELECT timezone
                                FROM tenants
                                WHERE id = :tenantId
                                  AND status IN ('ACTIVE', 'TRIAL')
                                """
                )
                .param("tenantId", tenantId)
                .query(
                        (rs, rowNum) ->
                                ZoneId.of(
                                        rs.getString("timezone")
                                )
                )
                .optional();
    }
}
