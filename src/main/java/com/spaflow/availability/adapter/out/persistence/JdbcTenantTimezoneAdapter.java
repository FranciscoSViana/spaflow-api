package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.shared.domain.policy.TenantTimezonePolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.ZoneId;
import java.util.UUID;

@Repository
public class JdbcTenantTimezoneAdapter implements TenantTimezonePort {

    private final JdbcTemplate jdbcTemplate;

    public JdbcTenantTimezoneAdapter(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public ZoneId timezone(UUID tenantId) {

        if (tenantId == null) {

            throw new IllegalArgumentException(
                    "Tenant é obrigatório."
            );
        }

        String timezone = jdbcTemplate.query(
                """
                        SELECT timezone
                        FROM tenants
                        WHERE id = ?
                        """,
                rs -> rs.next()
                        ? rs.getString("timezone")
                        : null,
                tenantId
        );

        if (timezone == null || timezone.isBlank()) {

            throw new IllegalArgumentException(
                    "Tenant inexistente ou sem fuso horário."
            );
        }

        try {

            return TenantTimezonePolicy.resolve(timezone);

        } catch (IllegalArgumentException exception) {

            throw new IllegalStateException(
                    "Fuso horário inválido configurado no tenant.",
                    exception
            );
        }
    }
}
