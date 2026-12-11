package com.spaflow.shared.security;

import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.AuthenticationRole;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
class AuthorizationContextIsolationTest {

    private final UUID userId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private UserRepositoryPort users;

    @Mock
    private TenantRepositoryPort tenants;

    @Mock
    private TenantMembershipRepositoryPort memberships;

    private PermissionAuthorizationService permissions;

    private PlatformAuthorizationService platform;

    private TenantAuthorizationService tenant;

    @BeforeEach
    void setUp() {

        permissions = new PermissionAuthorizationService(
                jdbc,
                users,
                tenants
        );

        platform = new PlatformAuthorizationService(
                jdbc,
                users
        );

        tenant = new TenantAuthorizationService(
                memberships,
                users,
                tenants
        );
    }

    @Test
    void shouldRejectCustomerFromPlatformPermissions() {

        var authentication = authentication(
                AuthenticationRole.CUSTOMER
        );

        assertFalse(
                permissions.can(
                        authentication,
                        "platform.tenants.read",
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
    void shouldRejectCustomerFromTenantPermissions() {

        var authentication = authentication(
                AuthenticationRole.CUSTOMER
        );

        assertFalse(
                permissions.can(
                        authentication,
                        "tenant.bookings.read",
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
    void shouldRejectCustomerFromPlatformAdministration() {

        assertFalse(
                platform.isAdministrator(
                        authentication(
                                AuthenticationRole.CUSTOMER
                        )
                )
        );

        verifyNoInteractions(jdbc, users);
    }

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationRole.class,
            names = {
                    "TENANT_OWNER",
                    "TENANT_ADMIN",
                    "TENANT_MANAGER",
                    "TENANT_STAFF"
            }
    )
    void shouldRejectTenantRoleFromPlatformAdministration(
            AuthenticationRole role
    ) {

        assertFalse(
                platform.isAdministrator(
                        authentication(role)
                )
        );

        verifyNoInteractions(jdbc, users);
    }

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationRole.class,
            names = {
                    "CUSTOMER",
                    "PLATFORM_OWNER",
                    "PLATFORM_ADMIN",
                    "PLATFORM_SUPPORT",
                    "PLATFORM_AUDITOR"
            }
    )
    void shouldRejectNonTenantContextFromTenantAccess(
            AuthenticationRole role
    ) {

        assertFalse(
                tenant.canAccess(
                        authentication(role)
                )
        );

        verifyNoInteractions(
                memberships,
                users,
                tenants
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationRole.class,
            names = {
                    "CUSTOMER",
                    "PLATFORM_OWNER",
                    "PLATFORM_ADMIN",
                    "PLATFORM_SUPPORT",
                    "PLATFORM_AUDITOR"
            }
    )
    void shouldRejectNonTenantContextFromTenantRead(
            AuthenticationRole role
    ) {

        assertFalse(
                tenant.canRead(
                        authentication(role),
                        tenantId
                )
        );

        verifyNoInteractions(
                memberships,
                users,
                tenants
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationRole.class,
            names = {
                    "CUSTOMER",
                    "PLATFORM_OWNER",
                    "PLATFORM_ADMIN",
                    "PLATFORM_SUPPORT",
                    "PLATFORM_AUDITOR"
            }
    )
    void shouldRejectNonTenantContextFromTenantManagement(
            AuthenticationRole role
    ) {

        assertFalse(
                tenant.canManage(
                        authentication(role),
                        tenantId
                )
        );

        verifyNoInteractions(
                memberships,
                users,
                tenants
        );
    }

    @Test
    void shouldRejectNullAuthentication() {

        assertFalse(
                permissions.can(
                        null,
                        "platform.tenants.read",
                        null
                )
        );

        assertFalse(
                platform.isAdministrator(null)
        );

        assertFalse(
                tenant.canAccess(null)
        );

        verifyNoInteractions(
                jdbc,
                memberships,
                users,
                tenants
        );
    }

    private JwtAuthenticationToken authentication(
            AuthenticationRole role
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

        if (role.isTenant()) {

            builder.claim(
                    "tenant_id",
                    tenantId.toString()
            );
        }

        return new JwtAuthenticationToken(
                builder.build(),
                List.of()
        );
    }
}
