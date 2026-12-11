package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.PlatformRoleRepositoryPort;
import com.spaflow.identity.domain.model.AuthenticationRole;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcPlatformRoleRepositoryAdapter
        implements PlatformRoleRepositoryPort {

    private final JdbcTemplate jdbcTemplate;

    public JdbcPlatformRoleRepositoryAdapter(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<AuthenticationRole> findActiveRoleByUserId(
            UUID userId
    ) {

        Objects.requireNonNull(
                userId,
                "Usuário obrigatório."
        );

        List<String> roles = jdbcTemplate.queryForList(
                """
                        SELECT r.code
                          FROM platform_access_memberships m
                          JOIN access_roles r
                            ON r.id = m.role_id
                           AND r.tenant_id IS NULL
                          JOIN users u
                            ON u.id = m.user_id
                         WHERE m.user_id = ?
                           AND m.status = 'ACTIVE'
                           AND u.status = 'ACTIVE'
                           AND u.email_verified_at IS NOT NULL
                        """,
                String.class,
                userId
        );

        if (roles.size() != 1) {
            return Optional.empty();
        }

        try {

            AuthenticationRole role =
                    AuthenticationRole.valueOf(
                            roles.getFirst()
                    );

            return role.isPlatform()
                    ? Optional.of(role)
                    : Optional.empty();

        } catch (IllegalArgumentException exception) {

            return Optional.empty();
        }
    }
}
