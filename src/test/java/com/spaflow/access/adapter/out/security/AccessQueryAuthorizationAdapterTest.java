package com.spaflow.access.adapter.out.security;

import com.spaflow.access.application.port.out.AccessQueryPort;
import com.spaflow.shared.security.PermissionAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AccessQueryAuthorizationAdapterTest {

    private static final UUID ACTOR_ID =
            UUID.randomUUID();

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID OTHER_TENANT_ID =
            UUID.randomUUID();

    private static final String TENANT_PERMISSION =
            "tenant.roles.manage";

    private static final String PLATFORM_PERMISSION =
            "platform.roles.manage";

    private AccessQueryPort queryPort;

    private PermissionAuthorizationService authorization;

    private JdbcTemplate jdbc;

    private AccessQueryAuthorizationAdapter adapter;

    @BeforeEach
    void setUp() {

        queryPort = mock(AccessQueryPort.class);

        authorization = mock(
                PermissionAuthorizationService.class
        );

        jdbc = mock(JdbcTemplate.class);

        adapter = new AccessQueryAuthorizationAdapter(
                queryPort,
                authorization,
                jdbc
        );
    }

    @Test
    void shouldRejectAnonymousPlatformQuery() {

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requirePlatformOwner(
                        null, PLATFORM_PERMISSION
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectAnonymousTenantQuery() {

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requireTenantOwner(
                        null, TENANT_ID
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectMissingTenant() {

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requireTenantOwner(
                        tenantOwner(), null
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectNonJwtPlatformAuthentication() {

        var authentication =
                new UsernamePasswordAuthenticationToken(
                        "administrator",
                        null,
                        List.of()
                );

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requirePlatformOwner(
                        authentication,
                        PLATFORM_PERMISSION
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectNonJwtTenantAuthentication() {

        var authentication =
                new UsernamePasswordAuthenticationToken(
                        "administrator",
                        null,
                        List.of()
                );

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requireTenantOwner(
                        authentication,
                        TENANT_ID
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectUnauthenticatedJwt() {

        var authentication = tenantOwner();

        authentication.setAuthenticated(false);

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requireTenantOwner(
                        authentication,
                        TENANT_ID
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectInvalidActorIdentifier() {

        var authentication = token(
                "invalid",
                "TENANT",
                "TENANT_OWNER",
                TENANT_ID
        );

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requireTenantOwner(
                        authentication,
                        TENANT_ID
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectCustomerPlatformQuery() {

        var authentication = token(
                ACTOR_ID.toString(),
                "CUSTOMER",
                "CUSTOMER",
                null
        );

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requirePlatformOwner(
                        authentication,
                        PLATFORM_PERMISSION
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectCustomerTenantQuery() {

        var authentication = token(
                ACTOR_ID.toString(),
                "CUSTOMER",
                "CUSTOMER",
                null
        );

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requireTenantOwner(
                        authentication,
                        TENANT_ID
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectTenantTokenForPlatformQuery() {

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requirePlatformOwner(
                        tenantOwner(),
                        PLATFORM_PERMISSION
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectTenantTokenWithoutTenantClaim() {

        var authentication = token(
                ACTOR_ID.toString(),
                "TENANT",
                "TENANT_OWNER",
                null
        );

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requireTenantOwner(
                        authentication,
                        TENANT_ID
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectCrossTenantQuery() {

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requireTenantOwner(
                        tenantOwner(),
                        OTHER_TENANT_ID
                )
        );

        verifyNoDependencies();
    }

    @Test
    void shouldRejectInactiveTenantOwner() {

        var authentication = tenantOwner();

        when(queryPort.isActiveTenantOwner(
                TENANT_ID,
                ACTOR_ID
        )).thenReturn(false);

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requireTenantOwner(
                        authentication,
                        TENANT_ID
                )
        );

        verify(queryPort)
                .isActiveTenantOwner(
                        TENANT_ID, ACTOR_ID
                );

        verifyNoInteractions(
                authorization, jdbc
        );
    }

    @Test
    void shouldRejectTenantOwnerWithoutPermission() {

        var authentication = tenantOwner();

        when(queryPort.isActiveTenantOwner(
                TENANT_ID, ACTOR_ID
        )).thenReturn(true);

        when(authorization.can(
                authentication,
                TENANT_PERMISSION,
                TENANT_ID
        )).thenReturn(false);

        assertThrows(
                AccessDeniedException.class,
                () -> adapter.requireTenantOwner(
                        authentication,
                        TENANT_ID
                )
        );

        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldAuthorizeActiveTenantOwner() {

        var authentication = tenantOwner();

        when(queryPort.isActiveTenantOwner(
                TENANT_ID, ACTOR_ID
        )).thenReturn(true);

        when(authorization.can(
                authentication,
                TENANT_PERMISSION,
                TENANT_ID
        )).thenReturn(true);

        assertDoesNotThrow(
                () -> adapter.requireTenantOwner(
                        authentication,
                        TENANT_ID
                )
        );

        var order = inOrder(
                queryPort,
                authorization
        );

        order.verify(queryPort)
                .isActiveTenantOwner(
                        TENANT_ID, ACTOR_ID
                );

        order.verify(authorization)
                .can(
                        authentication,
                        TENANT_PERMISSION,
                        TENANT_ID
                );

        verifyNoInteractions(jdbc);
    }

    private JwtAuthenticationToken tenantOwner() {

        return token(
                ACTOR_ID.toString(),
                "TENANT",
                "TENANT_OWNER",
                TENANT_ID
        );
    }

    private JwtAuthenticationToken token(
            String subject,
            String context,
            String role,
            UUID tenantId
    ) {

        Instant now = Instant.now();

        var builder = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(subject)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("context", context)
                .claim("role", role);

        if (tenantId != null) {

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

    private void verifyNoDependencies() {

        verifyNoInteractions(
                queryPort,
                authorization,
                jdbc
        );
    }
}
