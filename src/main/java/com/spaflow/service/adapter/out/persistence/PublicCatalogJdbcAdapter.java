package com.spaflow.service.adapter.out.persistence;

import com.spaflow.service.application.port.out.PublicCatalogQueryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class PublicCatalogJdbcAdapter
        implements PublicCatalogQueryPort {

    private final JdbcTemplate jdbc;

    public PublicCatalogJdbcAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<PublicService> findServices(UUID tenantId) {
        return jdbc.query("""
                        SELECT
                            s.id,
                            s.name,
                            s.description,
                            c.name AS category,
                            s.duration_minutes,
                            s.price
                        FROM spa_services s
                        JOIN service_categories c
                          ON c.id = s.category_id
                         AND c.tenant_id = s.tenant_id
                        WHERE s.tenant_id = ?
                          AND s.status = 'ACTIVE'
                          AND s.public_visible = TRUE
                          AND c.active = TRUE
                        ORDER BY c.name, s.name
                        """,
                (rs, rowNum) -> new PublicService(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getString("category"),
                        rs.getInt("duration_minutes"),
                        rs.getBigDecimal("price")
                ),
                tenantId
        );
    }

    @Override
    public List<PublicProfessional> findProfessionals(
            UUID tenantId,
            UUID serviceId
    ) {
        return jdbc.query("""
                        SELECT
                            p.id,
                            p.full_name,
                            p.biography,
                            s.id AS service_id,
                            COALESCE(ps.custom_price, s.price)
                                AS effective_price,
                            COALESCE(
                                ps.custom_duration_minutes,
                                s.duration_minutes
                            ) AS effective_duration
                        FROM professional_services ps
                        JOIN professionals p
                          ON p.id = ps.professional_id
                         AND p.tenant_id = ps.tenant_id
                        JOIN spa_services s
                          ON s.id = ps.service_id
                         AND s.tenant_id = ps.tenant_id
                        JOIN service_categories c
                          ON c.id = s.category_id
                         AND c.tenant_id = s.tenant_id
                        WHERE ps.tenant_id = ?
                          AND ps.service_id = ?
                          AND p.status = 'ACTIVE'
                          AND p.public_visible = TRUE
                          AND s.status = 'ACTIVE'
                          AND s.public_visible = TRUE
                          AND c.active = TRUE
                        ORDER BY p.full_name
                        """,
                (rs, rowNum) -> new PublicProfessional(
                        rs.getObject("id", UUID.class),
                        rs.getString("full_name"),
                        rs.getString("biography"),
                        rs.getObject("service_id", UUID.class),
                        rs.getBigDecimal("effective_price"),
                        rs.getInt("effective_duration")
                ),
                tenantId,
                serviceId
        );
    }
}
