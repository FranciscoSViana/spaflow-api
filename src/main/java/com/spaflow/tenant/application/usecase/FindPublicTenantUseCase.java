package com.spaflow.tenant.application.usecase;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
public class FindPublicTenantUseCase {

    private final JdbcTemplate jdbc;

    public FindPublicTenantUseCase(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record PublicTenant(
            UUID id,
            String slug,
            String publicName,
            String logoUrl,
            String primaryColor,
            String secondaryColor,
            String timezone
    ) {
    }

    @Transactional(readOnly = true)
    public PublicTenant execute(String slug) {

        if (slug == null ||
                !slug.matches("[a-z0-9]+(?:-[a-z0-9]+)*") ||
                slug.length() > 100) {
            throw new ResponseStatusException(NOT_FOUND);
        }

        List<PublicTenant> results = jdbc.query(
                """
                        SELECT
                            t.id,
                            t.slug,
                            s.public_name,
                            s.logo_url,
                            s.primary_color,
                            s.secondary_color,
                            t.timezone
                        FROM tenants t
                        JOIN tenant_settings s
                          ON s.tenant_id = t.id
                        WHERE t.slug = ?
                          AND t.status IN ('ACTIVE', 'TRIAL')
                          AND s.public_booking_enabled = TRUE
                        """,
                (rs, rowNum) -> new PublicTenant(
                        rs.getObject("id", UUID.class),
                        rs.getString("slug"),
                        rs.getString("public_name"),
                        rs.getString("logo_url"),
                        rs.getString("primary_color"),
                        rs.getString("secondary_color"),
                        rs.getString("timezone")
                ),
                slug
        );

        if (results.isEmpty()) {
            throw new ResponseStatusException(
                    NOT_FOUND,
                    "Estabelecimento não disponível"
            );
        }

        return results.getFirst();
    }
}
