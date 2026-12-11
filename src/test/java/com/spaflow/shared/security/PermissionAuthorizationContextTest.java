package com.spaflow.shared.security;

import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.AuthenticationRole;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class PermissionAuthorizationContextTest {

    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private UserRepositoryPort users;

    @Mock
    private TenantRepositoryPort tenants;

    private PermissionAuthorizationService service;

    private final UUID userId =
            UUID.randomUUID();

    private final UUID tenantId =
            UUID.randomUUID();

    @BeforeEach
    void setUp() {

        service = new PermissionAuthorizationService(
                jdbc,
                users,
                tenants
        );
    }

    @Test
    void customerMustNotAccessPlatformPermissions() {

        assertFalse(
                service.can(
                        authentication(
                                AuthenticationRole.CUSTOMER,
                                null
                        ),
                        "platform.tenants.manage",
                        null
                )
        );

        verifyNoInteractions(
                jdbc,
                users,
                tenants
        );
    }

    @Test
    void customerMustNotAccessTenantPermissions() {

        assertFalse(
                service.can(
                        authentication(
                                AuthenticationRole.CUSTOMER,
                                null
                        ),
                        "tenant.roles.manage",
                        tenantId
                )
        );

        verifyNoInteractions(
                jdbc,
                users,
                tenants
        );
    }

    @Test
    void anonymousMustNotAccessPermissions() {

        assertFalse(
                service.can(
                        null,
                        "tenant.roles.manage",
                        tenantId
                )
        );

        verifyNoInteractions(
                jdbc,
                users,
                tenants
        );
    }

    @Test
    void platformTokenWithTenantClaimMustBeRejected() {

        assertFalse(
                service.can(
                        authentication(
                                AuthenticationRole.PLATFORM_OWNER,
                                tenantId
                        ),
                        "tenant.roles.manage",
                        tenantId
                )
        );

        verifyNoInteractions(
                jdbc,
                users,
                tenants
        );
    }

    @Test
    void tenantTokenWithoutTenantClaimMustBeRejected() {

        assertFalse(
                service.can(
                        authentication(
                                AuthenticationRole.TENANT_OWNER,
                                null
                        ),
                        "tenant.roles.manage",
                        tenantId
                )
        );

        verifyNoInteractions(
                jdbc,
                users,
                tenants
        );
    }

    @Test
    void invalidPermissionMustBeRejected() {

        assertFalse(
                service.can(
                        authentication(
                                AuthenticationRole.TENANT_OWNER,
                                tenantId
                        ),
                        " ",
                        tenantId
                )
        );

        verifyNoInteractions(
                jdbc,
                users,
                tenants
        );
    }

    private JwtAuthenticationToken authentication(
            AuthenticationRole role,
            UUID tenant
    ) {

        Instant now = Instant.now();

        Jwt.Builder builder = Jwt
                .withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("role", role.name())
                .claim(
                        "context",
                        role.context().name()
                );

        if (tenant != null) {
            builder.claim(
                    "tenant_id",
                    tenant.toString()
            );
        }

        return new JwtAuthenticationToken(
                builder.build(),
                List.of()
        );
    }
}
