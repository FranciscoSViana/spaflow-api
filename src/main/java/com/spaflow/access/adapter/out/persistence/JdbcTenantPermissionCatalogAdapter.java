package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.application.port.out.TenantPermissionCatalogPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class JdbcTenantPermissionCatalogAdapter implements TenantPermissionCatalogPort {

    private final JdbcTemplate jdbc;

    public JdbcTenantPermissionCatalogAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    public List<String> findTenantPermissionCodes() {

        List<String> permissions = jdbc.queryForList(
                """
                        SELECT code
                        FROM access_permissions
                        WHERE scope = 'TENANT'
                        ORDER BY code
                        """,
                String.class
        );

        return List.copyOf(permissions);
    }
}
