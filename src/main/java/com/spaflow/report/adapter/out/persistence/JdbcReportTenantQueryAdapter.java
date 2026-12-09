package com.spaflow.report.adapter.out.persistence;

import com.spaflow.report.application.port.out.ReportTenantQueryPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcReportTenantQueryAdapter
        implements ReportTenantQueryPort {

    private final JdbcClient jdbc;

    public JdbcReportTenantQueryAdapter(JdbcClient jdbc) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public Optional<ZoneId> findTimezone(UUID tenantId) {

        return jdbc.sql("""
                        SELECT timezone
                        FROM tenants
                        WHERE id = :tenantId
                          AND status IN ('ACTIVE', 'TRIAL')
                        """)
                .param("tenantId", tenantId)
                .query(String.class)
                .optional()
                .map(ZoneId::of);
    }
}
